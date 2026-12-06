package io.meshary.admin;

import io.meshary.HttpIntegrationTest;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class UploadSettingsTest extends HttpIntegrationTest {

    private static final String SETTINGS = "/api/v1/admin/settings/uploads";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String BOUNDARY = "settings-test";
    private static final JsonMapper JSON = new JsonMapper();

    @DynamicPropertySource
    static void ceiling(DynamicPropertyRegistry registry) {
        registry.add("meshary.storage.max-blob-bytes", () -> 1024);
    }

    @Test
    void administratorsLimitFileSizeAndFormatsForEveryUpload(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = browser()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin), "username=member&password=" + PASSWORD
                    + "&role=USER")).statusCode()).isEqualTo(201);
            assertThat(send(member, post(LOGIN, csrf(member), "username=member&password=" + PASSWORD)).statusCode()).isEqualTo(204);

            var defaults = JSON.readTree(get(admin, SETTINGS).body());
            assertThat(defaults.path("maxFileBytes").asLong()).isEqualTo(1024);
            assertThat(defaults.path("custom").asBoolean()).isFalse();
            assertThat(defaults.path("formats").size()).isEqualTo(12);
            assertThat(defaults.path("formats").valueStream().allMatch(format -> format.path("permitted").asBoolean())).isTrue();

            assertProblem(get(member, SETTINGS), 403, "operation_forbidden");
            assertProblem(send(member, put(csrf(member), "maxFileBytes=8&formats=stl")), 403, "operation_forbidden");

            assertProblem(send(admin, put(csrf(admin), "maxFileBytes=8")), 400, "invalid_upload_settings");
            assertProblem(send(admin, put(csrf(admin), "maxFileBytes=0&formats=stl")), 400, "invalid_upload_settings");
            assertProblem(send(admin, put(csrf(admin), "maxFileBytes=1025&formats=stl")), 400, "invalid_upload_settings");
            assertProblem(send(admin, put(csrf(admin), "maxFileBytes=big&formats=stl")), 400, "invalid_upload_settings");
            assertProblem(send(admin, put(csrf(admin), "maxFileBytes=8&formats=exe")), 400, "invalid_upload_settings");

            var model = JSON.readTree(send(member, post("/api/v1/models", csrf(member), "title=Gear")).body());
            var folder = "/api/v1/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files/";

            var saved = JSON.readTree(send(admin, put(csrf(admin), "maxFileBytes=8&formats=stl&formats=pdf")).body());
            assertThat(saved.path("maxFileBytes").asLong()).isEqualTo(8);
            assertThat(saved.path("custom").asBoolean()).isTrue();
            assertThat(saved.path("formats").valueStream().filter(format -> format.path("permitted").asBoolean())
                    .map(format -> format.path("extension").asString()).toList()).containsExactly("stl", "pdf");

            assertThat(upload(member, folder + UUID.randomUUID(), "ok.stl", 8).statusCode()).isEqualTo(201);
            assertProblem(upload(member, folder + UUID.randomUUID(), "big.stl", 9), 413, "blob_too_large");
            assertThat(JSON.readTree(upload(member, folder + UUID.randomUUID(), "big.stl", 9).body()).path("detail").asString())
                    .contains("8 bytes");
            assertProblem(upload(member, folder + UUID.randomUUID(), "part.obj", 4), 415, "file_type_disabled");
            assertProblem(upload(member, folder + UUID.randomUUID(), "part.exe", 4), 415, "unsupported_file_type");
            assertThat(upload(member, folder + UUID.randomUUID(), "manual.pdf", 4).statusCode()).isEqualTo(201);
            assertThat(get(member, folder.substring(0, folder.length() - 1)).body()).as("files").contains("ok.stl", "manual.pdf").doesNotContain("big.stl", "part.");

            var reset = JSON.readTree(send(admin, put(csrf(admin), "maxFileBytes=&formats=stl&formats=obj")).body());
            assertThat(reset.path("maxFileBytes").asLong()).isEqualTo(1024);
            assertThat(reset.path("custom").asBoolean()).isFalse();
            assertThat(upload(member, folder + UUID.randomUUID(), "part.obj", 100).statusCode()).isEqualTo(201);

            assertThat(output.getOut()).contains("Upload settings changed: maxFileBytes=8 types=2 actor=")
                    .contains("Upload settings changed: maxFileBytes=default types=2 actor=");
        }
    }

    private HttpRequest put(String token, String fields) {
        return request(SETTINGS).header("Content-Type", "application/x-www-form-urlencoded").header("X-CSRF-TOKEN", token)
                .PUT(HttpRequest.BodyPublishers.ofString(fields)).build();
    }

    private java.net.http.HttpResponse<String> upload(HttpClient client, String path, String name, int size) throws Exception {
        var body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes());
        body.writeBytes(new byte[size]);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes());
        return send(client, request(path).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Meshary-Path", name).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build());
    }
}
