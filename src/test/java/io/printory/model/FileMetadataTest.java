package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static io.printory.database.generated.Tables.FILE_METADATA;
import static org.assertj.core.api.Assertions.assertThat;

class FileMetadataTest extends HttpIntegrationTest {

    private static final String BOUNDARY = "metadata-test";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private DSLContext database;

    @Test
    void storesValidatedBrowserMeasurementsPerFileAndAllowsRetryAfterFailure() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var folder = folder(owner);
            var stl = upload(owner, folder, "part.stl", new byte[]{1, 2, 3});
            var obj = upload(owner, folder, "part.obj", new byte[]{1, 2, 3});
            var pdf = upload(owner, folder, "notes.pdf", new byte[]{9});
            int before = database.fetchCount(FILE_METADATA);
            assertThat(listed(owner, folder, stl).path("metadata").isNull()).isTrue();

            var failed = read(put(owner, stl, """
                    {"status":"FAILED","parserVersion":1,"error":"The STL has an invalid facet."}"""), 200);
            assertThat(failed.path("status").asString()).isEqualTo("FAILED");
            assertThat(listed(owner, folder, stl).path("metadata").path("error").asString()).contains("invalid facet");

            var succeeded = read(put(owner, stl, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[4,2.5,0],"triangles":12}"""), 200);
            assertThat(succeeded.path("dimensions").get(1).asDouble()).isEqualTo(2.5);
            var stored = listed(owner, folder, stl).path("metadata");
            assertThat(stored.path("status").asString()).isEqualTo("SUCCEEDED");
            assertThat(stored.path("error").isNull()).isTrue();
            assertThat(stored.path("triangles").asInt()).isEqualTo(12);
            assertThat(stored.path("unit").isNull()).isTrue();
            assertThat(listed(owner, folder, obj).path("metadata").isNull()).isTrue();
            assertThat(database.fetchCount(FILE_METADATA)).isEqualTo(before + 1);

            read(put(owner, obj, """
                    {"status":"SUCCEEDED","parserVersion":2,"dimensions":[1,1,1],"triangles":2}"""), 200);
            assertThat(database.fetchCount(FILE_METADATA)).isEqualTo(before + 2);
            assertProblem(put(owner, pdf, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2}"""), 400, "invalid_file_metadata");
        }
    }

    @Test
    void rejectsImplausibleOrInconsistentReports() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var folder = folder(owner);
            var stl = upload(owner, folder, "part.stl", new byte[]{1});
            var threeMf = upload(owner, folder, "part.3mf", new byte[]{1});
            var step = upload(owner, folder, "part.stp", new byte[]{1});
            int before = database.fetchCount(FILE_METADATA);
            var bad = new String[]{
                    "{}",
                    """
                    {"status":"DONE","parserVersion":1}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":0,"dimensions":[1,1,1],"triangles":2}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1],"triangles":2}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,-1,1],"triangles":2}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1e400,1,1],"triangles":2}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[2e9,1,1],"triangles":2}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":0}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":250001}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"unit":"mm"}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"objects":1}""",
                    """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"error":"x"}""",
                    """
                    {"status":"FAILED","parserVersion":1}""",
                    """
                    {"status":"FAILED","parserVersion":1,"error":"two\\nlines"}""",
                    """
                    {"status":"FAILED","parserVersion":1,"error":"%s"}""".formatted("x".repeat(201)),
                    """
                    {"status":"FAILED","parserVersion":1,"error":"no","triangles":3}""",
            };
            for (var body : bad) {
                assertProblem(put(owner, stl, body), 400, "invalid_file_metadata");
            }
            assertProblem(put(owner, threeMf, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2}"""), 400, "invalid_file_metadata");
            assertProblem(put(owner, threeMf, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"unit":"mm"}"""), 400, "invalid_file_metadata");
            read(put(owner, threeMf, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"unit":"mm","objects":3}"""), 200);
            assertProblem(put(owner, step, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"unit":"cm"}"""), 400, "invalid_file_metadata");
            read(put(owner, step, """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2,"unit":"mm"}"""), 200);
            assertProblem(send(owner, request(stl).header("Content-Type", "text/plain")
                    .header("X-CSRF-TOKEN", csrf(owner)).PUT(HttpRequest.BodyPublishers.ofString("x")).build()), 415, "unsupported_content_type");
            assertThat(database.fetchCount(FILE_METADATA)).isEqualTo(before + 2);
        }
    }

    @Test
    void metadataFollowsTheOwnerAuthorizationOfTheFile() throws Exception {
        try (var owner = browser(); var other = browser(); var anonymous = browser()) {
            signInOwner(owner);
            read(send(owner, post("/api/v1/admin/accounts", csrf(owner), "username=metadata-other&password=" + PASSWORD
                    + "&role=USER")), 201);
            assertThat(send(other, post("/api/v1/auth/login", csrf(other),
                    "username=metadata-other&password=" + PASSWORD)).statusCode()).isEqualTo(204);
            int before = database.fetchCount(FILE_METADATA);
            var folder = folder(owner);
            var file = upload(owner, folder, "private.stl", new byte[]{1});
            var body = """
                    {"status":"SUCCEEDED","parserVersion":1,"dimensions":[1,1,1],"triangles":2}""";
            assertProblem(put(anonymous, file, body), 401, "authentication_required");
            assertProblem(put(other, file, body), 404, "draft_not_found");
            assertProblem(put(owner, file.replace(file.substring(file.lastIndexOf('/') + 1), UUID.randomUUID().toString()), body),
                    404, "draft_file_not_found");
            assertProblem(send(owner, request(file + "/metadata").header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(body)).build()), 403, "csrf_validation_failed");
            assertThat(database.fetchCount(FILE_METADATA)).isEqualTo(before);
        }
    }

    private HttpResponse<String> put(HttpClient client, String file, String body) throws Exception {
        return send(client, request(file + "/metadata").header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrf(client)).PUT(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private JsonNode listed(HttpClient client, String folder, String file) throws Exception {
        var id = file.substring(file.lastIndexOf('/') + 1);
        for (var entry : read(get(client, folder), 200)) {
            if (entry.path("id").asString().equals(id)) {
                return entry;
            }
        }
        throw new AssertionError("File not listed");
    }

    private String upload(HttpClient client, String folder, String name, byte[] bytes) throws Exception {
        var path = folder + "/" + UUID.randomUUID();
        var request = request(path).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Printory-Path", name).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString("--" + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                                + "Content-Type: application/octet-stream\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(bytes),
                        HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n"))).build();
        read(send(client, request), 201);
        return path;
    }

    private String folder(HttpClient client) throws Exception {
        var model = read(send(client, post("/api/v1/models", csrf(client), "title=Metadata")), 201);
        return "/api/v1/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files";
    }

    private void signInOwner(HttpClient client) throws Exception {
        if (read(get(client, SETUP), 200).path("required").asBoolean()) {
            read(send(client, post(SETUP, csrf(client), CREDENTIALS)), 201);
        }
        assertThat(send(client, post("/api/v1/auth/login", csrf(client), CREDENTIALS)).statusCode()).isEqualTo(204);
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
