package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RevisionPublishTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String BOUNDARY = "publish-test";

    @Test
    void publishingFreezesTheDraftAsRevisionOneAndMakesItCurrent() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = createModel(member, "Frozen");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            assertThat(model.path("revision").isNull()).isTrue();
            assertThat(upload(member, id, draft, UUID.randomUUID().toString(), "gear.stl", new byte[]{1, 2}).statusCode()).isEqualTo(201);

            var published = publish(member, id, draft, "changelog=" + enc("  First release  "));
            assertThat(published.statusCode()).isEqualTo(201);
            var body = JSON.readTree(published.body());
            assertThat(body.path("sequence").asInt()).isEqualTo(1);
            assertThat(body.path("changelog").asString()).isEqualTo("First release");
            assertThat(body.path("fileCount").asInt()).isEqualTo(1);

            var shown = JSON.readTree(get(member, "/api/v1/models/" + id).body());
            assertThat(shown.path("revision").asInt()).isEqualTo(1);
            assertThat(shown.path("draftId").isNull()).isTrue();

            // The draft is gone: it can no longer be published again or receive files.
            assertProblem(publish(member, id, draft, ""), 404, "draft_not_found");
            assertProblem(upload(member, id, draft, UUID.randomUUID().toString(), "late.stl", new byte[]{3}), 404, "draft_not_found");
            assertThat(JSON.readTree(get(member, "/api/v1/models?q=gear").body()).path("items")).hasSize(1);
        }
    }

    @Test
    void anEmptyDraftIsRefusedAndStaysADraft() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = createModel(member, "Empty");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            assertProblem(publish(member, id, draft, ""), 409, "revision_empty");
            var after = JSON.readTree(get(member, "/api/v1/models/" + id).body());
            assertThat(after.path("draftId").asString()).isEqualTo(draft);
            assertThat(after.path("revision").isNull()).isTrue();
            assertThat(upload(member, id, draft, UUID.randomUUID().toString(), "ok.stl", new byte[]{1}).statusCode()).isEqualTo(201);
            assertThat(publish(member, id, draft, "").statusCode()).isEqualTo(201);
        }
    }

    @Test
    void rejectsOtherAccountsMissingTokensAndBadChangelogs() throws Exception {
        try (var admin = browser(); var member = member(admin); var other = member(admin)) {
            var model = createModel(member, "Private");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            upload(member, id, draft, UUID.randomUUID().toString(), "a.stl", new byte[]{1});

            assertProblem(publish(other, id, draft, ""), 404, "draft_not_found");
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts/" + draft + "/publish", null, "")), 403, "csrf_validation_failed");
            assertProblem(publish(member, id, UUID.randomUUID().toString(), ""), 404, "draft_not_found");
            assertProblem(publish(member, id, draft, "changelog=" + "x".repeat(1001)), 400, "invalid_model_metadata");
            assertProblem(publish(member, id, draft, "changelog=" + enc("bad\u0007bell")), 400, "invalid_model_metadata");
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("draftId").asString()).isEqualTo(draft);

            var blank = JSON.readTree(publish(member, id, draft, "changelog=" + enc("   ")).body());
            assertThat(blank.path("changelog").isNull()).isTrue();
        }
    }

    @Test
    void theDatabaseItselfRefusesFilesOnPublishedRevisions() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = createModel(member, "Guarded");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            var file = UUID.randomUUID().toString();
            upload(member, id, draft, file, "a.stl", new byte[]{1});
            assertThat(publish(member, id, draft, "").statusCode()).isEqualTo(201);

            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("database/printory.db"));
                 var statement = connection.createStatement()) {
                assertThatThrownBy(() -> statement.executeUpdate("UPDATE revision_files SET relative_path = 'x.stl' WHERE id = '" + file + "'"))
                        .hasMessageContaining("never modified");
                assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO revision_files (revision_id, id, model_id, owner_id, blob_id, relative_path, kind, created_at)"
                        + " SELECT revision_id, 'new-file', model_id, owner_id, blob_id, 'b.stl', kind, created_at FROM revision_files WHERE id = '" + file + "'"))
                        .hasMessageContaining("only draft revisions");
            }
        }
    }

    @Test
    void concurrentPublishesOfOneDraftYieldExactlyOneRevision() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = createModel(member, "Race");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            upload(member, id, draft, UUID.randomUUID().toString(), "a.stl", new byte[]{1});
            var token = csrf(member);
            var tasks = java.util.stream.IntStream.range(0, 4).mapToObj(i -> java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return send(member, post("/api/v1/models/" + id + "/drafts/" + draft + "/publish", token, "")).statusCode();
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            })).toList();
            var statuses = tasks.stream().map(java.util.concurrent.CompletableFuture::join).sorted().toList();
            assertThat(statuses).containsExactly(201, 404, 404, 404);
        }
    }

    @Test
    void aNewDraftCopiesTheCurrentRevisionsFilesAndPublishesAsTheNextRevision() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = createModel(member, "Evolving");
            var id = model.path("id").asString();
            var first = publishedWith(member, id, model.path("draftId").asString(), "a.stl", "b.stl");
            assertThat(first.path("sequence").asInt()).isEqualTo(1);

            var started = send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), ""));
            assertThat(started.statusCode()).isEqualTo(201);
            var draft = JSON.readTree(started.body());
            assertThat(draft.path("fileCount").asInt()).isEqualTo(2);
            assertThat(draft.path("baseRevisionId").asString()).isEqualTo(first.path("id").asString());
            var shown = JSON.readTree(get(member, "/api/v1/models/" + id).body());
            assertThat(shown.path("draftId").asString()).isEqualTo(draft.path("id").asString());
            assertThat(shown.path("revision").asInt()).isEqualTo(1);

            var files = JSON.readTree(get(member, "/api/v1/models/" + id + "/drafts/" + draft.path("id").asString() + "/files").body());
            assertThat(files).hasSize(2);
            assertThat(files.valueStream().map(file -> file.path("path").asString())).containsExactlyInAnyOrder("a.stl", "b.stl");

            assertThat(upload(member, id, draft.path("id").asString(), UUID.randomUUID().toString(), "c.stl", new byte[]{9}).statusCode()).isEqualTo(201);
            var second = JSON.readTree(publish(member, id, draft.path("id").asString(), "changelog=Added+c").body());
            assertThat(second.path("sequence").asInt()).isEqualTo(2);
            assertThat(second.path("fileCount").asInt()).isEqualTo(3);
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("revision").asInt()).isEqualTo(2);

            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("database/printory.db"));
                 var statement = connection.createStatement()) {
                var counts = statement.executeQuery("SELECT r.sequence, count(f.id), r.base_revision_id FROM revisions r"
                        + " LEFT JOIN revision_files f ON f.revision_id = r.id WHERE r.model_id = '" + id + "' GROUP BY r.id ORDER BY r.sequence");
                assertThat(counts.next()).isTrue();
                assertThat(counts.getInt(2)).isEqualTo(2);
                assertThat(counts.next()).isTrue();
                assertThat(counts.getInt(2)).isEqualTo(3);
                assertThat(counts.getString(3)).isEqualTo(first.path("id").asString());
            }

            // Starting again from the older revision copies only its files.
            var older = JSON.readTree(send(member, post("/api/v1/models/" + id + "/drafts?revision=" + first.path("id").asString(),
                    csrf(member), "")).body());
            assertThat(older.path("fileCount").asInt()).isEqualTo(2);
            assertThat(older.path("baseRevisionId").asString()).isEqualTo(first.path("id").asString());
        }
    }

    @Test
    void startingADraftIsRefusedWhenOneExistsOrTheRevisionIsNotYours() throws Exception {
        try (var admin = browser(); var member = member(admin); var other = member(admin)) {
            var model = createModel(member, "Single draft");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), "")), 409, "draft_exists");
            var first = publishedWith(member, id, draft, "a.stl");
            var other1 = createModel(other, "Theirs");
            var theirs = publishedWith(other, other1.path("id").asString(), other1.path("draftId").asString(), "t.stl");

            assertProblem(send(other, post("/api/v1/models/" + id + "/drafts", csrf(other), "")), 404, "model_not_found");
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts", null, "")), 403, "csrf_validation_failed");
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts?revision=" + UUID.randomUUID(), csrf(member), "")),
                    404, "revision_not_found");
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts?revision=" + theirs.path("id").asString(), csrf(member), "")),
                    404, "revision_not_found");
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts?revision=not-a-uuid", csrf(member), "")), 400, "invalid_request");
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("draftId").isNull()).isTrue();

            assertThat(send(member, post("/api/v1/models/" + id + "/drafts?revision=" + first.path("id").asString(), csrf(member), "")).statusCode())
                    .isEqualTo(201);
            assertProblem(send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), "")), 409, "draft_exists");
        }
    }

    @Test
    void concurrentDraftStartsCreateExactlyOneDraft() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var model = createModel(member, "Draft race");
            var id = model.path("id").asString();
            publishedWith(member, id, model.path("draftId").asString(), "a.stl");
            var token = csrf(member);
            var tasks = java.util.stream.IntStream.range(0, 4).mapToObj(i -> java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return send(member, post("/api/v1/models/" + id + "/drafts", token, "")).statusCode();
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            })).toList();
            assertThat(tasks.stream().map(java.util.concurrent.CompletableFuture::join).sorted().toList()).containsExactly(201, 409, 409, 409);
        }
    }

    private JsonNode publishedWith(HttpClient client, String model, String draft, String... paths) throws Exception {
        for (var path : paths) {
            assertThat(upload(client, model, draft, UUID.randomUUID().toString(), path, path.getBytes(UTF_8)).statusCode()).isEqualTo(201);
        }
        var response = publish(client, model, draft, "");
        assertThat(response.statusCode()).isEqualTo(201);
        return JSON.readTree(response.body());
    }

    private JsonNode createModel(HttpClient client, String title) throws Exception {
        var response = send(client, post("/api/v1/models", csrf(client), "title=" + enc(title)));
        assertThat(response.statusCode()).isEqualTo(201);
        return JSON.readTree(response.body());
    }

    private HttpResponse<String> publish(HttpClient client, String model, String draft, String fields) throws Exception {
        return send(client, post("/api/v1/models/" + model + "/drafts/" + draft + "/publish", csrf(client), fields));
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

    private HttpClient member(HttpClient admin) throws Exception {
        if (JSON.readTree(get(admin, SETUP).body()).path("required").asBoolean()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
        }
        if (get(admin, ME).statusCode() != 200) {
            assertThat(send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
        }
        var fields = "username=revisions-" + UUID.randomUUID().toString().substring(0, 8) + "&password=" + PASSWORD;
        assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin), fields + "&role=USER")).statusCode()).isEqualTo(201);
        var client = browser();
        assertThat(send(client, post("/api/v1/auth/login", csrf(client), fields)).statusCode()).isEqualTo(204);
        return client;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, UTF_8);
    }
}
