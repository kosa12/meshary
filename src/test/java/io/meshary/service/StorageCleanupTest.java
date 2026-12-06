package io.meshary.service;

import io.meshary.HttpIntegrationTest;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.meshary.database.generated.Tables.BLOBS;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class StorageCleanupTest extends HttpIntegrationTest {

    private static final String API = "/api/v1";
    private static final String LOGIN = API + "/auth/login";
    private static final String BOUNDARY = "cleanup-test";
    private static final JsonMapper JSON = new JsonMapper();
    private static final long FOREVER = Long.MAX_VALUE;

    @Autowired
    private StorageCleanup cleanup;

    @Autowired
    private DSLContext database;

    @Test
    void removesOnlyUnreferencedFilesAndOnlyAfterTheGracePeriod(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = browser()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(send(admin, post(API + "/admin/accounts", csrf(admin), "username=member&password=" + PASSWORD
                    + "&role=USER")).statusCode()).isEqualTo(201);
            assertThat(send(member, post(LOGIN, csrf(member), "username=member&password=" + PASSWORD)).statusCode()).isEqualTo(204);
            var adminId = JSON.readTree(get(admin, ME).body()).path("id").asString();
            var memberId = JSON.readTree(get(member, ME).body()).path("id").asString();

            var kept = bytes(1);
            var dropped = bytes(2);
            var model = create(admin);
            var folder = folder(model);
            var keptFile = UUID.randomUUID().toString();
            var droppedFile = UUID.randomUUID().toString();
            assertThat(upload(admin, folder + "/" + keptFile, "kept.stl", kept).statusCode()).isEqualTo(201);
            assertThat(upload(admin, folder + "/" + droppedFile, "dropped.stl", dropped).statusCode()).isEqualTo(201);
            var memberModel = create(member);
            var memberFolder = folder(memberModel);
            var memberFile = UUID.randomUUID().toString();
            assertThat(upload(member, memberFolder + "/" + memberFile, "same.stl", kept).statusCode()).isEqualTo(201);
            assertThat(send(admin, delete(folder + "/" + droppedFile, csrf(admin))).statusCode()).isEqualTo(204);

            var droppedPath = path(adminId, dropped);
            assertThat(droppedPath).exists();

            // Recently used files are protected, and only administrators can run the cleanup.
            assertProblem(send(member, post(API + "/admin/storage/cleanup", csrf(member), "")), 403, "operation_forbidden");
            var early = JSON.readTree(send(admin, post(API + "/admin/storage/cleanup", csrf(admin), "")).body());
            assertThat(early.path("files").asInt()).isZero();
            assertThat(droppedPath).exists();

            var result = cleanup.run(FOREVER);
            assertThat(result.files()).isEqualTo(1);
            assertThat(result.bytes()).isEqualTo(dropped.length);
            assertThat(droppedPath).doesNotExist();
            assertThat(database.fetchCount(BLOBS, BLOBS.OWNER_ID.eq(adminId))).isEqualTo(1);
            assertThat(path(adminId, kept)).exists();
            assertThat(path(memberId, kept)).exists();
            assertThat(get(admin, folder + "/" + keptFile).statusCode()).isEqualTo(200);
            assertThat(cleanup.run(FOREVER).files()).isZero();

            // A published revision keeps its file; a deleted model frees only its owner's copy.
            var revision = JSON.readTree(send(admin, post(API + "/models/" + model.path("id").asString() + "/drafts/"
                    + model.path("draftId").asString() + "/publish", csrf(admin), "changelog=first")).body());
            assertThat(cleanup.run(FOREVER).files()).isZero();
            assertThat(get(admin, API + "/models/" + model.path("id").asString() + "/revisions/" + revision.path("id").asString()
                    + "/files/" + keptFile).statusCode()).isEqualTo(200);
            assertThat(send(member, delete(API + "/models/" + memberModel.path("id").asString(), csrf(member))).statusCode())
                    .isEqualTo(204);
            assertThat(cleanup.run(FOREVER).files()).isEqualTo(1);
            assertThat(path(memberId, kept)).doesNotExist();
            assertThat(path(adminId, kept)).exists();

            // A removed file can be uploaded again.
            var again = create(admin);
            assertThat(upload(admin, folder(again) + "/" + UUID.randomUUID(), "dropped.stl", dropped).statusCode()).isEqualTo(201);
            assertThat(path(adminId, dropped)).exists();

            assertThat(output.getOut()).contains("Storage cleanup by administrator: files=0 bytes=0 failures=0 actor=" + adminId);
        }
    }

    private Path path(String owner, byte[] content) throws Exception {
        return dataDir.resolve("models").resolve(owner).resolve(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
    }

    private static byte[] bytes(int fill) {
        var data = new byte[40];
        Arrays.fill(data, (byte) fill);
        return data;
    }

    private JsonNode create(HttpClient client) throws Exception {
        return JSON.readTree(send(client, post(API + "/models", csrf(client), "title=Gear")).body());
    }

    private static String folder(JsonNode model) {
        return API + "/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files";
    }

    private HttpRequest delete(String path, String token) {
        return request(path).header("X-CSRF-TOKEN", token).DELETE().build();
    }

    private HttpResponse<String> upload(HttpClient client, String path, String name, byte[] data) throws Exception {
        var body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes());
        body.writeBytes(data);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes());
        return send(client, request(path).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Meshary-Path", name).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build());
    }
}
