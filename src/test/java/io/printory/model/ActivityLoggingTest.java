package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class ActivityLoggingTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String BOUNDARY = "logging-test";

    @Test
    void logsModelCreationAndFileUploadsWithIdentifiersButNotUserText(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var owner = JSON.readTree(get(member, ME).body()).path("id").asString();
            var title = "Secret title\nWARN forged log line";
            var model = JSON.readTree(send(member, post("/api/v1/models", csrf(member), "title=" + enc(title))).body());
            var id = model.path("id").asString();
            assertThat(output.getOut()).contains("Model created: model=" + id + " owner=" + owner + " imported=false");

            var fileId = UUID.randomUUID().toString();
            var uploaded = upload(member, id, model.path("draftId").asString(), fileId, "parts/gear.stl", new byte[]{1, 2, 3, 4});
            assertThat(uploaded.statusCode()).isEqualTo(201);
            assertThat(output.getOut()).contains("File uploaded: model=" + id + " file=" + fileId
                    + " path=parts/gear.stl kind=MESH bytes=4 owner=" + owner);

            // Repeating an upload with the same file id changes nothing, so it is not logged again.
            assertThat(upload(member, id, model.path("draftId").asString(), fileId, "parts/gear.stl", new byte[]{1, 2, 3, 4}).statusCode())
                    .isEqualTo(200);
            assertThat(count(output.getOut(), "File uploaded: model=" + id)).isEqualTo(1);

            assertThat(output.getOut()).doesNotContain("Secret title").doesNotContain("forged log line");
        }
    }

    @Test
    void logsEachImportedModelOnceEvenWhenTheKeyIsRepeated(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var first = JSON.readTree(send(member, post("/api/v1/models", csrf(member), "title=One&importKey=log-key")).body());
            var again = send(member, post("/api/v1/models", csrf(member), "title=Two&importKey=log-key"));
            assertThat(again.statusCode()).isEqualTo(200);
            assertThat(count(output.getOut(), "Model created: model=" + first.path("id").asString())).isEqualTo(1);
            assertThat(output.getOut()).contains("model=" + first.path("id").asString() + " owner=").contains("imported=true");
        }
    }

    @Test
    void doesNotLogRejectedUploadsAsUploaded(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = JSON.readTree(send(member, post("/api/v1/models", csrf(member), "title=Reject")).body());
            var response = upload(member, model.path("id").asString(), model.path("draftId").asString(), UUID.randomUUID().toString(),
                    "tool.exe", new byte[]{1});
            assertThat(response.statusCode()).isEqualTo(415);
            assertThat(output.getOut()).doesNotContain("File uploaded: model=" + model.path("id").asString());
        }
    }

    private HttpResponse<String> upload(HttpClient client, String model, String draft, String file, String path, byte[] bytes) throws Exception {
        var request = request("/api/v1/models/" + model + "/drafts/" + draft + "/files/" + file)
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Printory-Path", enc(path)).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString("--" + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                                + "Content-Type: application/octet-stream\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(bytes),
                        HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n"))).build();
        return send(client, request);
    }

    private static int count(String text, String needle) {
        return text.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    private HttpClient member(HttpClient admin) throws Exception {
        if (JSON.readTree(get(admin, SETUP).body()).path("required").asBoolean()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
        }
        if (get(admin, ME).statusCode() != 200) {
            assertThat(send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
        }
        var name = "logging-" + UUID.randomUUID().toString().substring(0, 8);
        var fields = "username=" + name + "&password=" + PASSWORD;
        assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin), fields + "&role=USER")).statusCode()).isEqualTo(201);
        var client = browser();
        assertThat(send(client, post("/api/v1/auth/login", csrf(client), fields)).statusCode()).isEqualTo(204);
        return client;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, UTF_8);
    }
}
