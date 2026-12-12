package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class StorageQuotaTest extends HttpIntegrationTest {

    private static final String ACCOUNTS = "/api/v1/admin/accounts";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String BOUNDARY = "quota-test";
    private static final JsonMapper JSON = new JsonMapper();

    @Test
    void refusesNewStorageOverTheQuotaButNotFilesTheAccountAlreadyHolds(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = browser()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            var created = JSON.readTree(send(admin, post(ACCOUNTS, csrf(admin), "username=member&password=" + PASSWORD
                    + "&role=USER")).body());
            var quotaPath = ACCOUNTS + "/" + created.path("id").asString() + "/quota";
            assertThat(send(member, post(LOGIN, csrf(member), "username=member&password=" + PASSWORD)).statusCode()).isEqualTo(204);

            assertProblem(send(member, post(quotaPath, csrf(member), "quotaBytes=10")), 403, "operation_forbidden");
            assertProblem(send(admin, post(quotaPath, csrf(admin), "quotaBytes=-1")), 400, "invalid_account_details");
            assertProblem(send(admin, post(quotaPath, csrf(admin), "quotaBytes=lots")), 400, "invalid_account_details");
            assertProblem(send(admin, post(ACCOUNTS + "/" + UUID.randomUUID() + "/quota", csrf(admin), "quotaBytes=10")),
                    404, "account_not_found");
            assertThat(send(admin, post(quotaPath, csrf(admin), "quotaBytes=10")).statusCode()).isEqualTo(204);
            assertThat(output.getOut()).contains("Account quota changed: account=" + created.path("id").asString() + " quotaBytes=10 actor=");

            var model = JSON.readTree(send(member, post("/api/v1/models", csrf(member), "title=Gear")).body());
            var folder = "/api/v1/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files";
            var first = UUID.randomUUID().toString();
            assertThat(upload(member, folder + "/" + first, "a.stl", 6, 1).statusCode()).isEqualTo(201);
            assertThat(JSON.readTree(get(member, "/api/v1/me/storage").body()).path("usedBytes").asLong()).isEqualTo(6);
            assertThat(JSON.readTree(get(member, "/api/v1/me/storage").body()).path("quotaBytes").asLong()).isEqualTo(10);

            // Another 6 distinct bytes would make 12 of 10; the same bytes under a new name cost nothing.
            assertProblem(upload(member, folder + "/" + UUID.randomUUID(), "b.stl", 6, 2), 413, "quota_exceeded");
            assertThat(upload(member, folder + "/" + UUID.randomUUID(), "copy.stl", 6, 1).statusCode()).isEqualTo(201);
            assertThat(JSON.readTree(get(member, "/api/v1/me/storage").body()).path("usedBytes").asLong()).isEqualTo(6);

            var listed = account(admin, "member");
            assertThat(listed.path("usedBytes").asLong()).isEqualTo(6);
            assertThat(listed.path("quotaBytes").asLong()).isEqualTo(10);
            assertThat(account(admin, "owner").path("quotaBytes").isNull()).isTrue();

            // Lowering the quota below current use keeps the files and only blocks new ones.
            assertThat(send(admin, post(quotaPath, csrf(admin), "quotaBytes=2")).statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(get(member, folder).body()).size()).isEqualTo(2);
            assertProblem(upload(member, folder + "/" + UUID.randomUUID(), "c.stl", 1, 3), 413, "quota_exceeded");

            // No limit again.
            assertThat(send(admin, post(quotaPath, csrf(admin), "quotaBytes=")).statusCode()).isEqualTo(204);
            assertThat(upload(member, folder + "/" + UUID.randomUUID(), "b.stl", 6, 2).statusCode()).isEqualTo(201);
            assertThat(account(admin, "member").path("quotaBytes").isNull()).isTrue();
            assertThat(JSON.readTree(get(member, "/api/v1/me/storage").body()).path("usedBytes").asLong()).isEqualTo(12);

            assertThat(send(admin, post(quotaPath, csrf(admin), "quotaBytes=18")).statusCode()).isEqualTo(204);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var a = pool.submit(() -> upload(member, folder + "/" + UUID.randomUUID(), "x.stl", 6, 3));
                var b = pool.submit(() -> upload(member, folder + "/" + UUID.randomUUID(), "y.stl", 6, 4));
                assertThat(java.util.List.of(a.get().statusCode(), b.get().statusCode())).containsExactlyInAnyOrder(201, 413);
            }
            assertThat(account(admin, "member").path("usedBytes").asLong()).isEqualTo(18);
            assertThat(send(member, request("/api/v1/models/" + model.path("id").asString())
                    .header("X-CSRF-TOKEN", csrf(member)).DELETE().build()).statusCode()).isEqualTo(204);
            assertThat(account(admin, "member").path("usedBytes").asLong()).isZero();
        }
    }

    private JsonNode account(HttpClient admin, String name) throws Exception {
        for (var entry : JSON.readTree(get(admin, ACCOUNTS).body())) {
            if (entry.path("username").asString().equals(name)) {
                return entry;
            }
        }
        throw new AssertionError("No account " + name);
    }

    private HttpResponse<String> upload(HttpClient client, String path, String name, int size, int fill) throws Exception {
        var body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes());
        var data = new byte[size];
        java.util.Arrays.fill(data, (byte) fill);
        body.writeBytes(data);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes());
        return send(client, request(path).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Meshary-Path", name).header("X-CSRF-TOKEN", csrf(client))
                .PUT(java.net.http.HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build());
    }
}
