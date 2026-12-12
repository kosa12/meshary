package io.meshary.model;

import io.meshary.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class BulkModelsTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();

    @DynamicPropertySource
    static void limit(DynamicPropertyRegistry registry) {
        registry.add("meshary.bulk.max-models", () -> 5);
    }

    @Test
    void retriesIndividuallyWhenOneFavoriteWriteFails(@Autowired DSLContext sql) throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var ids = List.of(model(member, "First"), model(member, "Blocked"), model(member, "Last"));
            sql.execute("CREATE TRIGGER reject_one BEFORE INSERT ON model_favorites WHEN NEW.model_id = '"
                    + UUID.fromString(ids.get(1)) + "' BEGIN SELECT RAISE(ABORT, 'fixture'); END");
            try {
                var response = bulk(member, "FAVORITE", ids, null);
                assertThat(response.path("succeeded").asInt()).isEqualTo(2);
                assertThat(response.path("results").get(1).path("code").asString()).isEqualTo("internal_error");
                for (var id : ids) {
                    assertThat(read(get(member, "/api/v1/models/" + id), 200).path("favorite").asBoolean())
                            .isEqualTo(!id.equals(ids.get(1)));
                }
            } finally {
                sql.execute("DROP TRIGGER reject_one");
            }
        }
    }

    @Test
    void addsAndRemovesCollectionsAndTagsForSeveralModelsAtOnce() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var ids = List.of(model(member, "A"), model(member, "B"), model(member, "C"));
            var shelf = label(member, "collections", "Shelf");
            var printed = label(member, "tags", "printed");

            var added = bulk(member, "ADD_COLLECTION", ids, shelf);
            assertThat(added.path("succeeded").asInt()).isEqualTo(3);
            assertThat(added.path("failed").asInt()).isZero();
            assertThat(added.path("results").valueStream().map(item -> item.path("id").asString()).toList()).containsExactlyElementsOf(ids);
            assertThat(bulk(member, "ADD_COLLECTION", ids, shelf).path("succeeded").asInt()).isEqualTo(3);
            assertThat(bulk(member, "ADD_TAG", ids.subList(0, 2), printed).path("succeeded").asInt()).isEqualTo(2);

            for (var id : ids) {
                assertThat(names(read(get(member, "/api/v1/models/" + id), 200).path("collections"))).containsExactly("Shelf");
            }
            assertThat(names(read(get(member, "/api/v1/models/" + ids.get(0)), 200).path("tags"))).containsExactly("printed");
            assertThat(read(get(member, "/api/v1/models/" + ids.get(2)), 200).path("tags")).isEmpty();

            assertThat(bulk(member, "REMOVE_TAG", ids, printed).path("succeeded").asInt()).isEqualTo(3);
            assertThat(read(get(member, "/api/v1/models/" + ids.get(0)), 200).path("tags")).isEmpty();
            assertThat(bulk(member, "remove_collection", ids, shelf).path("succeeded").asInt()).isEqualTo(3);
            assertThat(read(get(member, "/api/v1/models/" + ids.get(1)), 200).path("collections")).isEmpty();
        }
    }

    @Test
    void togglesFavoritesAndDeletesWithPartialFailureReporting() throws Exception {
        try (var admin = browser(); var member = member(admin); var other = member(admin)) {
            var mine = List.of(model(member, "One"), model(member, "Two"));
            var foreign = model(other, "Foreign");
            var unknown = UUID.randomUUID().toString();
            var mixed = List.of(mine.get(0), foreign, unknown, mine.get(1), mine.get(0));

            var favorited = bulk(member, "FAVORITE", mixed, null);
            assertThat(favorited.path("succeeded").asInt()).isEqualTo(2);
            assertThat(favorited.path("failed").asInt()).isEqualTo(2);
            assertThat(favorited.path("results")).hasSize(4);
            var failures = favorited.path("results").valueStream().filter(item -> !item.path("ok").asBoolean()).toList();
            assertThat(failures.stream().map(item -> item.path("code").asString()).distinct().toList()).containsExactly("model_not_found");
            assertThat(read(get(other, "/api/v1/models/" + foreign), 200).path("favorite").asBoolean()).isFalse();
            assertThat(read(get(member, "/api/v1/models/" + mine.get(1)), 200).path("favorite").asBoolean()).isTrue();

            assertThat(bulk(member, "UNFAVORITE", mine, null).path("succeeded").asInt()).isEqualTo(2);
            assertThat(read(get(member, "/api/v1/models/" + mine.get(0)), 200).path("favorite").asBoolean()).isFalse();

            var deleted = bulk(member, "DELETE", List.of(mine.get(0), foreign, mine.get(1)), null);
            assertThat(deleted.path("succeeded").asInt()).isEqualTo(2);
            assertThat(deleted.path("failed").asInt()).isEqualTo(1);
            assertProblem(get(member, "/api/v1/models/" + mine.get(0)), 404, "model_not_found");
            assertThat(read(get(other, "/api/v1/models/" + foreign), 200).path("title").asString()).isEqualTo("Foreign");
            assertThat(bulk(member, "DELETE", mine, null).path("succeeded").asInt()).isZero();
        }
    }

    @Test
    void refusesLabelsThatAreNotTheCallersOrOfTheWrongKindWithoutChangingAnything() throws Exception {
        try (var admin = browser(); var owner = member(admin); var intruder = member(admin)) {
            var models = List.of(model(owner, "Mine"));
            var tag = label(owner, "tags", "secret");
            var collection = label(owner, "collections", "shelf");
            var foreignModel = model(intruder, "Theirs");

            assertProblem(post(intruder, "ADD_TAG", List.of(foreignModel), tag), 404, "label_not_found");
            assertProblem(post(owner, "ADD_COLLECTION", models, tag), 404, "label_not_found");
            assertProblem(post(owner, "ADD_TAG", models, collection), 404, "label_not_found");
            assertProblem(post(owner, "ADD_TAG", models, UUID.randomUUID().toString()), 404, "label_not_found");
            assertThat(read(get(owner, "/api/v1/models/" + models.get(0)), 200).path("tags")).isEmpty();
            assertThat(read(get(intruder, "/api/v1/models/" + foreignModel), 200).path("tags")).isEmpty();

            var crossed = bulk(owner, "ADD_TAG", List.of(models.get(0), foreignModel), tag);
            assertThat(crossed.path("succeeded").asInt()).isEqualTo(1);
            assertThat(read(get(intruder, "/api/v1/models/" + foreignModel), 200).path("tags")).isEmpty();
            assertThat(bulk(admin, "FAVORITE", List.of(models.get(0)), null).path("failed").asInt()).isEqualTo(1);
        }
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        try (var admin = browser(); var member = member(admin); var anonymous = browser()) {
            var id = model(member, "X");
            var label = label(member, "tags", "t");
            assertProblem(post(member, "FAVORITE", List.of(), null), 400, "invalid_bulk_request");
            assertProblem(post(member, "FAVORITE", List.of("not-a-uuid"), null), 400, "invalid_bulk_request");
            assertProblem(post(member, null, List.of(id), null), 400, "invalid_bulk_request");
            assertProblem(post(member, "EXPLODE", List.of(id), null), 400, "invalid_bulk_request");
            assertProblem(post(member, "ADD_TAG", List.of(id), null), 400, "invalid_bulk_request");
            assertProblem(post(member, "ADD_TAG", List.of(id), "nope"), 400, "invalid_bulk_request");
            var tooMany = java.util.stream.IntStream.range(0, 6).mapToObj(_ -> UUID.randomUUID().toString()).toList();
            assertProblem(post(member, "FAVORITE", tooMany, null), 400, "invalid_bulk_request");
            assertThat(bulk(member, "FAVORITE", tooMany.subList(0, 5), null).path("failed").asInt()).isEqualTo(5);
            assertThat(bulk(member, "FAVORITE", List.of(id, id, id), label).path("results")).hasSize(1);

            assertProblem(post(anonymous, "FAVORITE", List.of(id), null), 401, "authentication_required");
            var noToken = request("/api/v1/models/bulk").header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("action=FAVORITE&ids=" + id)).build();
            assertProblem(send(member, noToken), 403, "csrf_validation_failed");
        }
    }

    @Test
    void parsesActionNamesLeniently() {
        assertThat(BulkAction.parse(" add_tag ")).isEqualTo(BulkAction.ADD_TAG);
        assertThat(BulkAction.ADD_TAG.labelKind()).isEqualTo(LabelKind.TAG);
        assertThat(BulkAction.REMOVE_COLLECTION.labelKind()).isEqualTo(LabelKind.COLLECTION);
        assertThat(BulkAction.DELETE.labelKind()).isNull();
    }

    private JsonNode bulk(HttpClient client, String action, List<String> ids, String label) throws Exception {
        return read(post(client, action, ids, label), 200);
    }

    private HttpResponse<String> post(HttpClient client, String action, List<String> ids, String label) throws Exception {
        var fields = new StringBuilder();
        if (action != null) {
            fields.append("action=").append(enc(action));
        }
        ids.forEach(id -> fields.append(fields.isEmpty() ? "" : "&").append("ids=").append(enc(id)));
        if (label != null) {
            fields.append(fields.isEmpty() ? "" : "&").append("label=").append(enc(label));
        }
        return send(client, post("/api/v1/models/bulk", csrf(client), fields.toString()));
    }

    private static List<String> names(JsonNode array) {
        return array.valueStream().map(item -> item.path("name").asString()).collect(Collectors.toList());
    }

    private HttpResponse<String> write(HttpClient client, String path, String fields) throws Exception {
        return send(client, post(path, csrf(client), fields));
    }

    private String model(HttpClient client, String title) throws Exception {
        return read(write(client, "/api/v1/models", "title=" + enc(title)), 201).path("id").asString();
    }

    private String label(HttpClient client, String kind, String name) throws Exception {
        return read(write(client, "/api/v1/" + kind, "name=" + enc(name)), 201).path("id").asString();
    }

    private HttpClient member(HttpClient admin) throws Exception {
        if (read(get(admin, SETUP), 200).path("required").asBoolean()) {
            read(send(admin, post(SETUP, csrf(admin), CREDENTIALS)), 201);
        }
        if (get(admin, ME).statusCode() != 200) {
            assertThat(send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
        }
        var name = "bulk-" + UUID.randomUUID().toString().substring(0, 8);
        var fields = "username=" + name + "&password=" + PASSWORD;
        read(send(admin, post("/api/v1/admin/accounts", csrf(admin), fields + "&role=USER")), 201);
        var client = browser();
        assertThat(send(client, post("/api/v1/auth/login", csrf(client), fields)).statusCode()).isEqualTo(204);
        return client;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, UTF_8);
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
