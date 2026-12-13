package io.meshary.model;

import io.meshary.HttpIntegrationTest;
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
        try (var member = member()) {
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
        try (var member = member()) {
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
        try (var member = member(); var other = member()) {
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
        try (var member = member()) {
            var model = createModel(member, "Guarded");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            var file = UUID.randomUUID().toString();
            upload(member, id, draft, file, "a.stl", new byte[]{1});
            assertThat(publish(member, id, draft, "").statusCode()).isEqualTo(201);

            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("database/meshary.db"));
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
        try (var member = member()) {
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
        try (var member = member()) {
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

            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("database/meshary.db"));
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
        try (var member = member(); var other = member()) {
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
        try (var member = member()) {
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

    @Test
    void draftFilesCanBeRemovedOnlyFromTheOwnersDraft() throws Exception {
        try (var member = member(); var other = member()) {
            var model = createModel(member, "Removable");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            var keep = UUID.randomUUID().toString();
            var drop = UUID.randomUUID().toString();
            upload(member, id, draft, keep, "keep.stl", new byte[]{1});
            upload(member, id, draft, drop, "drop.stl", new byte[]{2});
            var path = "/api/v1/models/" + id + "/drafts/" + draft + "/files/" + drop;

            assertProblem(send(other, delete(path, csrf(other))), 404, "draft_not_found");
            assertProblem(send(member, delete(path, null)), 403, "csrf_validation_failed");
            assertThat(send(member, delete(path, csrf(member))).statusCode()).isEqualTo(204);
            assertProblem(send(member, delete(path, csrf(member))), 404, "draft_file_not_found");
            var files = JSON.readTree(get(member, "/api/v1/models/" + id + "/drafts/" + draft + "/files").body());
            assertThat(files).hasSize(1);
            assertThat(files.get(0).path("id").asString()).isEqualTo(keep);

            var published = publish(member, id, draft, "");
            assertThat(published.statusCode()).isEqualTo(201);
            assertProblem(send(member, delete(path.replace(drop, keep), csrf(member))), 404, "draft_not_found");
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("revision").asInt()).isEqualTo(1);
        }
    }

    @Test
    void pathsAreUniqueInADraftIgnoringCaseButUploadsStayIdempotent() throws Exception {
        try (var member = member()) {
            var model = createModel(member, "Unique paths");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            var first = UUID.randomUUID().toString();
            assertThat(upload(member, id, draft, first, "parts/Gear.stl", new byte[]{1}).statusCode()).isEqualTo(201);
            assertThat(upload(member, id, draft, first, "parts/Gear.stl", new byte[]{1}).statusCode()).isEqualTo(200);
            assertProblem(upload(member, id, draft, UUID.randomUUID().toString(), "parts/gear.STL", new byte[]{2}), 409, "path_taken");
            assertThat(upload(member, id, draft, UUID.randomUUID().toString(), "other/Gear.stl", new byte[]{2}).statusCode()).isEqualTo(201);
            assertThat(send(member, delete("/api/v1/models/" + id + "/drafts/" + draft + "/files/" + first, csrf(member))).statusCode())
                    .isEqualTo(204);
            assertThat(upload(member, id, draft, UUID.randomUUID().toString(), "parts/Gear.stl", new byte[]{3}).statusCode()).isEqualTo(201);
        }
    }

    @Test
    void replacingAFileInANewDraftLeavesTheEarlierRevisionUntouched() throws Exception {
        try (var member = member()) {
            var model = createModel(member, "Replace one part");
            var id = model.path("id").asString();
            var first = publishedWith(member, id, model.path("draftId").asString(), "body.stl", "lid.stl");
            var draft = JSON.readTree(send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), "")).body()).path("id").asString();
            var files = JSON.readTree(get(member, "/api/v1/models/" + id + "/drafts/" + draft + "/files").body());
            var lid = files.valueStream().filter(file -> file.path("path").asString().equals("lid.stl")).findFirst().orElseThrow();

            assertThat(send(member, delete("/api/v1/models/" + id + "/drafts/" + draft + "/files/" + lid.path("id").asString(), csrf(member)))
                    .statusCode()).isEqualTo(204);
            assertThat(upload(member, id, draft, UUID.randomUUID().toString(), "lid.stl", "a new lid".getBytes(UTF_8)).statusCode()).isEqualTo(201);
            var second = JSON.readTree(publish(member, id, draft, "changelog=New+lid").body());
            assertThat(second.path("sequence").asInt()).isEqualTo(2);

            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("database/meshary.db"));
                 var statement = connection.createStatement()) {
                var rows = statement.executeQuery("SELECT r.sequence, f.relative_path, b.size_bytes FROM revisions r"
                        + " JOIN revision_files f ON f.revision_id = r.id JOIN blobs b ON b.id = f.blob_id AND b.owner_id = f.owner_id"
                        + " WHERE r.model_id = '" + id + "' AND f.relative_path = 'lid.stl' ORDER BY r.sequence");
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(1);
                assertThat(rows.getLong(3)).isEqualTo("lid.stl".length());
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(2);
                assertThat(rows.getLong(3)).isEqualTo("a new lid".length());
                var total = statement.executeQuery("SELECT count(*) FROM revision_files WHERE revision_id = '" + first.path("id").asString() + "'");
                assertThat(total.next()).isTrue();
                assertThat(total.getInt(1)).isEqualTo(2);
            }
        }
    }

    @Test
    void publishingRefusesDuplicatePathsThatPredateTheUniquenessRule() throws Exception {
        try (var member = member()) {
            var model = createModel(member, "Legacy duplicates");
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            var file = UUID.randomUUID().toString();
            upload(member, id, draft, file, "Same.stl", new byte[]{1});
            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dataDir.resolve("database/meshary.db"));
                 var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO revision_files (revision_id, id, model_id, owner_id, blob_id, relative_path, kind, created_at)"
                        + " SELECT revision_id, 'legacy-copy', model_id, owner_id, blob_id, 'same.stl', kind, created_at FROM revision_files WHERE id = '" + file + "'");
            }
            assertProblem(publish(member, id, draft, ""), 409, "duplicate_paths");
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("draftId").asString()).isEqualTo(draft);
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("revision").isNull()).isTrue();
        }
    }

    private HttpRequest delete(String path, String token) {
        var request = request(path);
        if (token != null) {
            request.header("X-CSRF-TOKEN", token);
        }
        return request.DELETE().build();
    }

    @Test
    void historyListsRevisionsAndServesTheirFilesAndDownloadsToTheOwnerOnly() throws Exception {
        try (var member = member(); var other = member()) {
            var model = createModel(member, "History");
            var id = model.path("id").asString();
            var first = publishedWith(member, id, model.path("draftId").asString(), "alpha.stl");
            var draft = JSON.readTree(send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), "")).body()).path("id").asString();
            upload(member, id, draft, UUID.randomUUID().toString(), "beta.stl", "beta.stl".getBytes(UTF_8));
            var second = JSON.readTree(publish(member, id, draft, "changelog=Added+beta").body());

            var list = JSON.readTree(get(member, "/api/v1/models/" + id + "/revisions").body());
            assertThat(list).hasSize(2);
            assertThat(list.get(0).path("sequence").asInt()).isEqualTo(2);
            assertThat(list.get(0).path("current").asBoolean()).isTrue();
            assertThat(list.get(0).path("changelog").asString()).isEqualTo("Added beta");
            assertThat(list.get(0).path("fileCount").asInt()).isEqualTo(2);
            assertThat(list.get(1).path("sequence").asInt()).isEqualTo(1);
            assertThat(list.get(1).path("current").asBoolean()).isFalse();
            assertThat(list.get(1).path("fileCount").asInt()).isEqualTo(1);

            var firstFiles = JSON.readTree(get(member, "/api/v1/models/" + id + "/revisions/" + first.path("id").asString() + "/files").body());
            assertThat(firstFiles).hasSize(1);
            var download = get(member, "/api/v1/models/" + id + "/revisions/" + first.path("id").asString() + "/files/"
                    + firstFiles.get(0).path("id").asString());
            assertThat(download.statusCode()).isEqualTo(200);
            assertThat(download.body()).isEqualTo("alpha.stl");
            assertThat(download.headers().firstValue("Cache-Control")).contains("no-store");
            assertThat(download.headers().firstValue("Content-Disposition")).hasValueSatisfying(value -> assertThat(value).contains("alpha.stl"));
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id + "/revisions/" + second.path("id").asString() + "/files").body())).hasSize(2);

            var revisionPath = "/api/v1/models/" + id + "/revisions/" + first.path("id").asString();
            assertProblem(get(other, "/api/v1/models/" + id + "/revisions"), 404, "model_not_found");
            assertProblem(get(other, revisionPath + "/files"), 404, "revision_not_found");
            assertProblem(get(other, revisionPath + "/files/" + firstFiles.get(0).path("id").asString()), 404, "draft_file_not_found");
            assertProblem(get(member, "/api/v1/models/" + id + "/revisions/" + UUID.randomUUID() + "/files"), 404, "revision_not_found");
            assertProblem(get(member, revisionPath + "/files/" + UUID.randomUUID()), 404, "draft_file_not_found");
            assertProblem(send(other, put(revisionPath + "/current", csrf(other))), 404, "model_not_found");
            assertProblem(send(member, put(revisionPath + "/current", null)), 403, "csrf_validation_failed");
        }
    }

    @Test
    void anEarlierRevisionCanBecomeCurrentWithoutLosingLaterOnesAndSearchFollowsIt() throws Exception {
        try (var member = member()) {
            var model = createModel(member, "Restorable");
            var id = model.path("id").asString();
            var first = publishedWith(member, id, model.path("draftId").asString(), "oldpart.stl");
            var draft = JSON.readTree(send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), "")).body()).path("id").asString();
            upload(member, id, draft, UUID.randomUUID().toString(), "newpart.stl", new byte[]{5});
            var second = JSON.readTree(publish(member, id, draft, "").body());

            assertThat(search(member, "newpart")).isEqualTo(1);
            assertThat(search(member, "oldpart")).isEqualTo(1);

            var restore = send(member, put("/api/v1/models/" + id + "/revisions/" + first.path("id").asString() + "/current", csrf(member)));
            assertThat(restore.statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id).body()).path("revision").asInt()).isEqualTo(1);
            var list = JSON.readTree(get(member, "/api/v1/models/" + id + "/revisions").body());
            assertThat(list).hasSize(2);
            assertThat(list.get(1).path("current").asBoolean()).isTrue();
            assertThat(list.get(0).path("current").asBoolean()).isFalse();
            assertThat(search(member, "newpart")).isZero();
            assertThat(search(member, "oldpart")).isEqualTo(1);
            assertThat(JSON.readTree(get(member, "/api/v1/models/" + id + "/revisions/" + second.path("id").asString() + "/files").body())).hasSize(2);

            assertThat(send(member, put("/api/v1/models/" + id + "/revisions/" + second.path("id").asString() + "/current", csrf(member))).statusCode())
                    .isEqualTo(204);
            assertThat(search(member, "newpart")).isEqualTo(1);
            assertProblem(send(member, put("/api/v1/models/" + id + "/revisions/" + UUID.randomUUID() + "/current", csrf(member))), 404, "revision_not_found");
        }
    }

    @Test
    void searchIgnoresDraftFilesOfAPublishedModelUntilTheyArePublished() throws Exception {
        try (var member = member()) {
            var model = createModel(member, "Draft search");
            var id = model.path("id").asString();
            upload(member, id, model.path("draftId").asString(), UUID.randomUUID().toString(), "firstdraftfile.stl", new byte[]{1});
            assertThat(search(member, "firstdraftfile")).isEqualTo(1);
            publish(member, id, model.path("draftId").asString(), "");
            assertThat(search(member, "firstdraftfile")).isEqualTo(1);

            var draft = JSON.readTree(send(member, post("/api/v1/models/" + id + "/drafts", csrf(member), "")).body()).path("id").asString();
            upload(member, id, draft, UUID.randomUUID().toString(), "pendingfile.stl", new byte[]{2});
            assertThat(search(member, "pendingfile")).isZero();
            assertThat(JSON.readTree(get(member, "/api/v1/models?format=stl").body()).path("items")).hasSize(1);
            publish(member, id, draft, "");
            assertThat(search(member, "pendingfile")).isEqualTo(1);
        }
    }

    private int search(HttpClient client, String word) throws Exception {
        return JSON.readTree(get(client, "/api/v1/models?q=" + word).body()).path("items").size();
    }

    private HttpRequest put(String path, String token) {
        var request = request(path).header("Content-Type", "application/x-www-form-urlencoded");
        if (token != null) {
            request.header("X-CSRF-TOKEN", token);
        }
        return request.PUT(HttpRequest.BodyPublishers.noBody()).build();
    }

    @Test
    void replacesRestoresAndDiscardsOnlyOwnedDraftFiles() throws Exception {
        try (var user = member(); var other = member()) {
            var model = createModel(user, "Compare");
            var id = model.path("id").asString();
            var root = "/api/v1/models/" + id;
            var first = model.path("draftId").asString();
            var original = UUID.randomUUID().toString();
            assertThat(upload(user, id, first, original, "gear.stl", "old".getBytes(UTF_8)).statusCode()).isEqualTo(201);
            assertThat(publish(user, id, first, "").statusCode()).isEqualTo(201);
            var cloned = send(user, post(root + "/drafts", csrf(user), ""));
            var draft = JSON.readTree(cloned.body()).path("id").asString();
            var path = root + "/drafts/" + draft;
            assertThat(JSON.readTree(get(user, root).body()).path("draftBaseId").asString()).isEqualTo(first);
            var next = UUID.randomUUID().toString();
            assertThat(upload(user, id, draft, next, "other.stl", new byte[]{1}, original).statusCode()).isEqualTo(409);
            assertThat(upload(other, id, draft, next, "gear.stl", new byte[]{1}, original).statusCode()).isEqualTo(404);
            var account = JSON.readTree(get(user, ME).body()).path("id").asString();
            var quota = "/api/v1/admin/accounts/" + account + "/quota";
            assertThat(send(sharedAdmin, post(quota, csrf(sharedAdmin), "quotaBytes=3")).statusCode()).isEqualTo(204);
            assertThat(upload(user, id, draft, next, "gear.stl", new byte[]{1}, original).statusCode()).isEqualTo(413);
            assertThat(get(user, path + "/files/" + original).body()).isEqualTo("old");
            assertThat(send(sharedAdmin, post(quota, csrf(sharedAdmin), "quotaBytes=6")).statusCode()).isEqualTo(204);
            assertThat(upload(user, id, draft, next, "gear.stl", "new".getBytes(UTF_8), original).statusCode()).isEqualTo(201);
            assertThat(upload(user, id, draft, UUID.randomUUID().toString(), "gear.stl", new byte[]{2}, original).statusCode()).isEqualTo(404);
            assertThat(get(user, path + "/files/" + next).body()).isEqualTo("new");
            var restore = path + "/files/" + UUID.randomUUID();
            var fields = "revision=" + first + "&source=" + original + "&replaces=" + next;
            assertThat(send(other, post(restore + "/restore", csrf(other), fields)).statusCode()).isEqualTo(404);
            assertThat(send(user, post(restore + "/restore", csrf(user), fields)).statusCode()).isEqualTo(201);
            assertThat(get(user, restore).body()).isEqualTo("old");
            assertThat(send(other, delete(path, csrf(other))).statusCode()).isEqualTo(404);
            assertThat(send(user, delete(path, csrf(user))).statusCode()).isEqualTo(204);
            assertThat(send(user, delete(root + "/drafts/" + first, csrf(user))).statusCode()).isEqualTo(404);
            assertThat(JSON.readTree(get(user, root).body()).path("draftId").isNull()).isTrue();
            assertThat(get(user, root + "/revisions/" + first + "/files/" + original).body()).isEqualTo("old");
            var blank = createModel(user, "Reset");
            var blankRoot = "/api/v1/models/" + blank.path("id").asString();
            var initial = blank.path("draftId").asString();
            assertThat(send(user, delete(blankRoot + "/drafts/" + initial, csrf(user))).statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(get(user, blankRoot).body()).path("draftId").asString()).isNotBlank().isNotEqualTo(initial);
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
        return upload(client, model, draft, file, path, bytes, null);
    }

    private HttpResponse<String> upload(HttpClient client, String model, String draft, String file, String path, byte[] bytes,
            String replaces) throws Exception {
        var builder = request("/api/v1/models/" + model + "/drafts/" + draft + "/files/" + file);
        if (replaces != null) builder.header("X-Meshary-Replaces", replaces);
        var request = builder
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Meshary-Path", enc(path)).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString("--" + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                                + "Content-Type: application/octet-stream\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(bytes),
                        HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n"))).build();
        return send(client, request);
    }

    // One administrator session for the whole class: logins are throttled per account, and every test needs a member.
    private static HttpClient sharedAdmin;

    private HttpClient member() throws Exception {
        if (sharedAdmin == null) {
            sharedAdmin = browser();
        }
        var admin = sharedAdmin;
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
