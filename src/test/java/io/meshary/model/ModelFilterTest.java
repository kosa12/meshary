package io.meshary.model;

import io.meshary.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class ModelFilterTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String BOUNDARY = "filter-test";

    @Test
    void favoritePlansKeepTheSameOrderAcrossPages(@Autowired DSLContext sql) throws Exception {
        try (var admin = browser(); var owner = member(admin)) {
            var account = read(get(owner, ME), 200).path("id").asString();
            sql.execute("""
                    WITH RECURSIVE seq(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM seq WHERE i<257)
                    INSERT INTO models(id,owner_id,title,created_at,updated_at)
                    SELECT printf('%08d-0000-0000-0000-000000000000',i),?,'Item '||i,i,i FROM seq
                    """, account);
            sql.execute("INSERT INTO model_favorites SELECT id,owner_id,created_at FROM models WHERE owner_id=?", account);
            assertThat(titles(owner, "favorite=true&page=5")).containsExactly(
                    "Item 7", "Item 6", "Item 5", "Item 4", "Item 3", "Item 2", "Item 1");
            sql.execute("DELETE FROM model_favorites WHERE owner_id=? AND created_at=1", account);
            assertThat(titles(owner, "favorite=true&page=5")).containsExactly(
                    "Item 7", "Item 6", "Item 5", "Item 4", "Item 3", "Item 2");
        }
    }

    @Test
    void favoritesAreIdempotentPrivateAndShownOnModels() throws Exception {
        try (var admin = browser(); var owner = member(admin); var other = member(admin)) {
            var first = model(owner, "First");
            var second = model(owner, "Second");
            for (int attempt = 0; attempt < 2; attempt++) {
                assertThat(write(owner, "PUT", "/api/v1/models/" + first + "/favorite", null).statusCode()).isEqualTo(204);
            }
            assertThat(read(get(owner, "/api/v1/models/" + first), 200).path("favorite").asBoolean()).isTrue();
            assertThat(read(get(owner, "/api/v1/models/" + second), 200).path("favorite").asBoolean()).isFalse();
            assertThat(titles(owner, "favorite=true")).containsExactly("First");
            assertThat(titles(owner, "")).containsExactlyInAnyOrder("First", "Second");

            assertProblem(write(other, "PUT", "/api/v1/models/" + first + "/favorite", null), 404, "model_not_found");
            assertProblem(write(other, "DELETE", "/api/v1/models/" + first + "/favorite", null), 404, "model_not_found");
            assertProblem(write(owner, "PUT", "/api/v1/models/" + UUID.randomUUID() + "/favorite", null), 404, "model_not_found");
            assertThat(titles(other, "favorite=true")).isEmpty();
            assertThat(titles(admin, "favorite=true")).isEmpty();

            for (int attempt = 0; attempt < 2; attempt++) {
                assertThat(write(owner, "DELETE", "/api/v1/models/" + first + "/favorite", null).statusCode()).isEqualTo(204);
            }
            assertThat(titles(owner, "favorite=true")).isEmpty();
            write(owner, "PUT", "/api/v1/models/" + second + "/favorite", null);
            assertThat(write(owner, "DELETE", "/api/v1/models/" + second, null).statusCode()).isEqualTo(204);
            assertThat(titles(owner, "favorite=true")).isEmpty();
            assertProblem(send(owner, request("/api/v1/models/" + first + "/favorite").PUT(HttpRequest.BodyPublishers.noBody()).build()),
                    403, "csrf_validation_failed");
        }
    }

    @Test
    void filtersByCollectionTagAndFormatAndCombinesThem() throws Exception {
        try (var admin = browser(); var member = member(admin); var other = member(admin)) {
            var gear = model(member, "Gear");
            var hinge = model(member, "Hinge");
            var lid = model(member, "Lid");
            var shelf = label(member, "collections", "Shelf");
            var printed = label(member, "tags", "Printed");
            write(member, "PUT", "/api/v1/models/" + gear + "/collections/" + shelf, null);
            write(member, "PUT", "/api/v1/models/" + hinge + "/collections/" + shelf, null);
            write(member, "PUT", "/api/v1/models/" + hinge + "/tags/" + printed, null);
            attach(member, gear, "gear.STL");
            attach(member, hinge, "hinge.step");
            attach(member, lid, "lid.stp");
            attach(member, lid, "lid.3mf");

            assertThat(titles(member, "collection=" + shelf)).containsExactlyInAnyOrder("Gear", "Hinge");
            assertThat(titles(member, "tag=" + printed)).containsExactly("Hinge");
            assertThat(titles(member, "collection=" + shelf + "&tag=" + printed)).containsExactly("Hinge");
            assertThat(titles(member, "format=stl")).containsExactly("Gear");
            assertThat(titles(member, "format=STEP")).containsExactlyInAnyOrder("Hinge", "Lid");
            assertThat(titles(member, "format=3mf")).containsExactly("Lid");
            assertThat(titles(member, "format=obj")).isEmpty();
            assertThat(titles(member, "collection=" + shelf + "&format=step")).containsExactly("Hinge");
            assertThat(titles(member, "collection=" + shelf + "&q=hin")).containsExactly("Hinge");
            assertThat(titles(member, "tag=" + shelf)).isEmpty();
            write(member, "PUT", "/api/v1/models/" + gear + "/favorite", null);
            assertThat(titles(member, "favorite=true&collection=" + shelf)).containsExactly("Gear");
            assertThat(titles(member, "favorite=false")).hasSize(3);

            assertThat(titles(other, "collection=" + shelf)).isEmpty();
            assertThat(titles(admin, "tag=" + printed)).isEmpty();
            write(member, "DELETE", "/api/v1/collections/" + shelf, null);
            assertThat(titles(member, "collection=" + shelf)).isEmpty();
        }
    }

    @Test
    void sortsByTitleCreatedUpdatedAndRelevanceAndPagesFilteredResults() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var banana = model(member, "banana lamp");
            Thread.sleep(5);
            model(member, "Apple holder");
            Thread.sleep(5);
            var cherry = model(member, "cherry");
            Thread.sleep(5);
            read(write(member, "PUT", "/api/v1/models/" + banana, "title=" + enc("banana lamp")), 200);
            Thread.sleep(5);
            var note = model(member, "Zeta note");
            Thread.sleep(5);
            read(write(member, "PUT", "/api/v1/models/" + note, "title=" + enc("Zeta note") + "&description=" + enc("fits a lamp")), 200);

            assertThat(titles(member, "sort=title")).containsExactly("Apple holder", "banana lamp", "cherry", "Zeta note");
            assertThat(titles(member, "sort=created")).containsExactly("Zeta note", "cherry", "Apple holder", "banana lamp");
            assertThat(titles(member, "sort=updated")).containsExactly("Zeta note", "banana lamp", "cherry", "Apple holder");
            assertThat(titles(member, "")).containsExactly("Zeta note", "cherry", "Apple holder", "banana lamp");
            assertThat(titles(member, "q=lamp&sort=title")).containsExactly("banana lamp", "Zeta note");
            assertThat(titles(member, "q=lamp")).containsExactly("banana lamp", "Zeta note");
            assertThat(titles(member, "q=lamp&sort=relevance")).containsExactly("banana lamp", "Zeta note");
            assertThat(titles(member, "q=lamp&sort=created")).containsExactly("Zeta note", "banana lamp");
            assertThat(cherry).isNotBlank();

            var first = read(get(member, "/api/v1/models?sort=title&size=2"), 200);
            assertThat(first.path("hasMore").asBoolean()).isTrue();
            var second = read(get(member, "/api/v1/models?sort=title&size=2&page=1"), 200);
            assertThat(second.path("items").get(0).path("title").asString()).isEqualTo("cherry");
            assertThat(second.path("items")).hasSize(2);
            assertThat(second.path("hasMore").asBoolean()).isFalse();
        }
    }

    @Test
    void rejectsInvalidFilterValues() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            for (var query : List.of("sort=random", "sort=relevance", "format=exe", "format=stl%00", "collection=nope", "tag=1234",
                    "favorite=maybe")) {
                var response = get(member, "/api/v1/models?" + query);
                assertThat(response.statusCode()).as("Query %s: %s", query, response.body()).isEqualTo(400);
            }
            assertProblem(get(member, "/api/v1/models?sort=relevance"), 400, "invalid_filter");
            assertProblem(get(member, "/api/v1/models?format=exe"), 400, "invalid_filter");
            assertThat(get(member, "/api/v1/models?collection=").statusCode()).isEqualTo(200);
            assertProblem(get(browser(), "/api/v1/models?favorite=true"), 401, "authentication_required");
        }
    }

    private List<String> titles(HttpClient client, String query) throws Exception {
        return read(get(client, "/api/v1/models?size=50&" + query), 200).path("items").valueStream()
                .map(item -> item.path("title").asString()).toList();
    }

    private void attach(HttpClient client, String modelId, String path) throws Exception {
        var draft = read(get(client, "/api/v1/models/" + modelId), 200).path("draftId").asString();
        var request = request("/api/v1/models/" + modelId + "/drafts/" + draft + "/files/" + UUID.randomUUID())
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Meshary-Path", enc(path)).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString("--" + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                                + "Content-Type: application/octet-stream\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(UUID.randomUUID().toString().getBytes(UTF_8)),
                        HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n"))).build();
        read(send(client, request), 201);
    }

    private HttpResponse<String> write(HttpClient client, String method, String path, String fields) throws Exception {
        var builder = request(path).header("X-CSRF-TOKEN", csrf(client));
        if (fields != null) {
            builder.header("Content-Type", "application/x-www-form-urlencoded");
        }
        return send(client, builder.method(method, fields == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(fields)).build());
    }

    private String model(HttpClient client, String title) throws Exception {
        return read(write(client, "POST", "/api/v1/models", "title=" + enc(title)), 201).path("id").asString();
    }

    private String label(HttpClient client, String kind, String name) throws Exception {
        return read(write(client, "POST", "/api/v1/" + kind, "name=" + enc(name)), 201).path("id").asString();
    }

    private HttpClient member(HttpClient admin) throws Exception {
        if (read(get(admin, SETUP), 200).path("required").asBoolean()) {
            read(send(admin, post(SETUP, csrf(admin), CREDENTIALS)), 201);
        }
        if (get(admin, ME).statusCode() != 200) {
            assertThat(send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
        }
        var name = "filter-" + UUID.randomUUID().toString().substring(0, 8);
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
