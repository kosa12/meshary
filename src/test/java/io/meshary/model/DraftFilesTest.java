package io.meshary.model;

import io.meshary.HttpIntegrationTest;
import io.meshary.exception.DraftNotFoundException;
import io.meshary.service.DraftFiles;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import org.jooq.DSLContext;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.meshary.database.generated.Tables.BLOBS;
import static io.meshary.database.generated.Tables.MODELS;
import static io.meshary.database.generated.Tables.REVISIONS;
import static io.meshary.database.generated.Tables.REVISION_FILES;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(DraftFilesTest.UploadHandshake.class)
class DraftFilesTest extends HttpIntegrationTest {

    private static final String MODELS_API = "/api/v1/models";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String BOUNDARY = "meshary-integration-test";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private DSLContext database;

    @Autowired
    private DraftFiles draftFiles;

    @DynamicPropertySource
    static void uploadLimit(DynamicPropertyRegistry registry) {
        registry.add("meshary.storage.max-blob-bytes", () -> 1024);
    }

    @Test
    void attachesDownloadsAndDeduplicatesFilesWithIdempotentRetries() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var model = createModel(owner);
            var folder = filesPath(model);
            assertThat(read(get(owner, folder), 200)).isEmpty();
            var id = UUID.randomUUID().toString();
            var otherId = UUID.randomUUID().toString();
            var data = new byte[]{(byte) 0xf0, 0, (byte) 0xca, 10, (byte) 0xff};

            var created = read(send(owner, upload(folder + "/" + id, csrf(owner), "parts%2Fgear%20a.stl", data)), 201);
            assertThat(created.path("id").asString()).isEqualTo(id);
            assertThat(created.path("path").asString()).isEqualTo("parts/gear a.stl");
            assertThat(created.path("kind").asString()).isEqualTo("MESH");
            assertThat(created.path("sizeBytes").asLong()).isEqualTo(data.length);
            assertThat(created.path("format").asString()).isEqualTo("stl");
            var sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            assertThat(created.path("sha256").asString()).isEqualTo(sha256);
            assertThat(created.path("createdAt").asLong()).isPositive();
            assertThat(read(send(owner, upload(folder + "/" + id, csrf(owner), "renamed.obj", new byte[]{1})), 200))
                    .isEqualTo(created);
            var second = read(send(owner, upload(folder + "/" + otherId, csrf(owner), "gear-b.obj", data)), 201);
            assertThat(second.path("id").asString()).isEqualTo(otherId);
            assertThat(second.path("format").asString()).isEqualTo("obj");
            assertThat(second.path("sha256").asString()).isEqualTo(sha256);
            assertThat(read(get(owner, folder), 200)).hasSize(2);
            assertThat(database.selectDistinct(REVISION_FILES.BLOB_ID).from(REVISION_FILES)
                    .where(REVISION_FILES.REVISION_ID.eq(model.path("draftId").asString())).fetch()).hasSize(1);

            var download = owner.send(request(folder + "/" + id).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(download.statusCode()).isEqualTo(200);
            assertThat(download.headers().firstValue("Cache-Control")).contains("no-store");
            assertThat(download.headers().firstValue("Content-Disposition")).hasValueSatisfying(
                    header -> assertThat(header).startsWith("attachment;").contains("gear%20a.stl"));
            assertThat(download.headers().firstValue("Content-Type")).contains("application/octet-stream");
            assertThat(download.headers().firstValue("Content-Length")).contains(Integer.toString(data.length));
            assertThat(download.body()).isEqualTo(data);

            var secondModel = createModel(owner);
            var secondFolder = filesPath(secondModel);
            read(send(owner, upload(secondFolder + "/" + id, csrf(owner), "other.stl", data)), 201);
            var modelId = model.path("id").asString();
            assertThat(send(owner, request(MODELS_API + "/" + modelId)
                    .header("X-CSRF-TOKEN", csrf(owner)).DELETE().build()).statusCode()).isEqualTo(204);
            assertThat(database.fetchCount(REVISION_FILES.where(REVISION_FILES.MODEL_ID.eq(modelId)))).isZero();
            var retained = owner.send(request(secondFolder + "/" + id).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(retained.statusCode()).isEqualTo(200);
            assertThat(retained.body()).isEqualTo(data);
        }
    }

    @Test
    void rejectsUnauthorizedInvalidOversizedAndPublishedDraftUploads() throws Exception {
        try (var admin = browser(); var member = browser(); var anonymous = browser()) {
            signInOwner(admin);
            var username = "private-file-owner";
            var memberFields = "username=" + username + "&password=" + PASSWORD;
            read(send(admin, post("/api/v1/admin/accounts", csrf(admin), memberFields + "&role=USER")), 201);
            assertThat(send(member, post(LOGIN, csrf(member), memberFields)).statusCode()).isEqualTo(204);
            var model = createModel(member);
            var folder = filesPath(model);
            var original = folder + "/" + UUID.randomUUID();
            var data = new byte[]{1, 2, 3};
            read(send(member, upload(original, csrf(member), "safe.stl", data)), 201);
            assertProblem(get(anonymous, original), 401, "authentication_required");
            assertProblem(get(admin, folder), 404, "draft_not_found");
            assertProblem(get(admin, original), 404, "draft_file_not_found");

            var newFile = folder + "/" + UUID.randomUUID();
            var oversized = new byte[1025];
            assertProblem(send(admin, upload(newFile, csrf(admin), "safe.stl", oversized)), 404, "draft_not_found");
            assertProblem(send(member, upload(newFile, null, "safe.stl", oversized)), 403, "csrf_validation_failed");
            assertProblem(send(member, upload(newFile, csrf(member), "../safe.stl", data)), 400, "invalid_upload");
            assertProblem(send(member, upload(newFile, csrf(member), "bad.exe", data)), 415, "unsupported_file_type");
            assertProblem(send(member, upload(newFile, csrf(member), "empty.stl", new byte[0])), 400, "invalid_upload");
            assertProblem(send(member, upload(newFile, csrf(member), "large.stl", oversized)), 413, "blob_too_large");
            assertThat(read(get(member, folder), 200)).hasSize(1);

            database.update(REVISIONS).set(REVISIONS.STATE, "PUBLISHED")
                    .where(REVISIONS.ID.eq(model.path("draftId").asString())).execute();
            assertProblem(send(member, upload(newFile, csrf(member), "safe.stl", data)), 404, "draft_not_found");
            assertProblem(get(member, original), 404, "draft_file_not_found");
        }
    }

    @Test
    void capsConcurrentUploadsAndLetsAnInterruptedFileBeRetried() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var folder = filesPath(createModel(owner));
            var first = folder + "/" + UUID.randomUUID();
            var second = folder + "/" + UUID.randomUUID();
            var third = folder + "/" + UUID.randomUUID();
            var token = csrf(owner);
            var bytes = new byte[]{1, 2, 3};
            try (var _ = beginUpload(owner, first, token); var _ = beginUpload(owner, second, token)) {
                assertProblem(send(owner, upload(third, token, "third.stl", bytes)), 429, "uploads_busy");
                assertThat(read(get(owner, folder), 200)).isEmpty();
            }
            HttpResponse<String> retried = send(owner, upload(first, token, "first.stl", bytes));
            for (int attempt = 0; retried.statusCode() == 429 && attempt < 20; attempt++) {
                Thread.sleep(25);
                retried = send(owner, upload(first, token, "first.stl", bytes));
            }
            assertThat(read(retried, 201).path("path").asString()).isEqualTo("first.stl");
            assertThat(read(get(owner, folder), 200)).hasSize(1);
        }
    }

    @Test
    void rechecksDraftAtFinalizationIfTheModelIsDeletedDuringIngestion() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var model = createModel(owner);
            var modelId = UUID.fromString(model.path("id").asString());
            var draftId = UUID.fromString(model.path("draftId").asString());
            var ownerId = UUID.fromString(read(get(owner, ME), 200).path("id").asString());
            var fileId = UUID.randomUUID();
            assertThat(draftFiles.findForUpload(ownerId, modelId, draftId, fileId)).isEmpty();
            int before = database.fetchCount(BLOBS.where(BLOBS.OWNER_ID.eq(ownerId.toString())));
            var input = new ByteArrayInputStream(fileId.toString().getBytes(UTF_8)) {
                @Override
                public int read(byte @NonNull [] bytes) {
                    database.deleteFrom(MODELS).where(MODELS.ID.eq(modelId.toString())).execute();
                    return super.read(bytes, 0, bytes.length);
                }
            };
            assertThatThrownBy(() -> draftFiles.attach(ownerId, modelId, draftId, fileId, UploadPath.parse("gear.obj"), input))
                    .isInstanceOf(DraftNotFoundException.class);
            assertThat(database.fetchCount(REVISION_FILES.where(REVISION_FILES.ID.eq(fileId.toString())))).isZero();
            assertThat(database.fetchCount(BLOBS.where(BLOBS.OWNER_ID.eq(ownerId.toString())
                    .and(BLOBS.STATE.eq("READY"))))).isEqualTo(before + 1);
        }
    }

    private void signInOwner(HttpClient client) throws Exception {
        if (read(get(client, SETUP), 200).path("required").asBoolean()) {
            read(send(client, post(SETUP, csrf(client), CREDENTIALS)), 201);
        }
        assertThat(send(client, post(LOGIN, csrf(client), CREDENTIALS)).statusCode()).isEqualTo(204);
    }

    private JsonNode createModel(HttpClient client) throws Exception {
        return read(send(client, post(MODELS_API, csrf(client), "title=Gear")), 201);
    }

    private static String filesPath(JsonNode model) {
        return MODELS_API + "/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files";
    }

    private Socket beginUpload(HttpClient owner, String path, String token) throws IOException {
        var uri = request(path).build().uri();
        var cookies = (CookieManager) owner.cookieHandler().orElseThrow();
        var session = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow();
        var socket = new Socket(uri.getHost(), uri.getPort());
        try {
            socket.setSoTimeout(3000);
            var headers = """
                    PUT %s HTTP/1.1
                    Host: %s
                    Cookie: JSESSIONID=%s
                    X-CSRF-TOKEN: %s
                    X-Meshary-Path: part.stl
                    Content-Type: multipart/form-data; boundary=%s
                    Content-Length: 1024
                    Expect: 100-continue

                    """.formatted(uri.getPath(), uri.getRawAuthority(), session.getValue(), token, BOUNDARY);
            socket.getOutputStream().write(headers.replace("\n", "\r\n").getBytes(US_ASCII));
            var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), US_ASCII));
            assertThat(reader.readLine()).startsWith("HTTP/1.1 100");
            assertThat(reader.readLine()).isEmpty();
            socket.getOutputStream().write((partStart() + "incomplete").getBytes(US_ASCII));
            return socket;
        } catch (IOException | RuntimeException | AssertionError failure) {
            socket.close();
            throw failure;
        }
    }

    private HttpRequest upload(String path, String token, String name, byte[] bytes) {
        var request = request(path).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Meshary-Path", name);
        if (token != null) {
            request.header("X-CSRF-TOKEN", token);
        }
        return request.PUT(HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString(partStart()),
                HttpRequest.BodyPublishers.ofByteArray(bytes),
                HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n"))).build();
    }

    private static String partStart() {
        return "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n";
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class UploadHandshake {

        @Bean
        WebServerFactoryCustomizer<TomcatServletWebServerFactory> acknowledgeOnBodyRead() {
            // The test waits for multipart parsing to start while the upload slot is held.
            return factory -> factory.addConnectorCustomizers(connector ->
                    connector.setProperty("continueResponseTiming", "onRead"));
        }
    }
}
