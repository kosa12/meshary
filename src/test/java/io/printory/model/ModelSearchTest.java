package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class ModelSearchTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String BOUNDARY = "search-test";

    @Autowired
    private DSLContext database;

    @Test
    void findsModelsByTitleDescriptionTagAndFilenameWithPrefixesAndAccents() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var gear = model(member, "title=" + enc("Planetary gear box") + "&description=" + enc("Compact reducer for robots"));
            var cafe = model(member, "title=" + enc("Café stand"));
            model(member, "title=Unrelated");
            var tag = label(member, "tags", "Printable");
            assertThat(write(member, "PUT", "/api/v1/models/" + gear + "/tags/" + tag, null).statusCode()).isEqualTo(204);
            attach(member, gear, "parts/housing_v2.stl");

            assertThat(search(member, "gear")).containsExactly("Planetary gear box");
            assertThat(search(member, "plan")).containsExactly("Planetary gear box");
            assertThat(search(member, "reducer robots")).containsExactly("Planetary gear box");
            assertThat(search(member, "printable")).containsExactly("Planetary gear box");
            assertThat(search(member, "housing")).containsExactly("Planetary gear box");
            assertThat(search(member, "v2")).containsExactly("Planetary gear box");
            assertThat(search(member, "CAFE")).containsExactly("Café stand");
            assertThat(search(member, "café")).containsExactly("Café stand");
            assertThat(search(member, "gear nothing")).isEmpty();
            assertThat(search(member, "zzzz")).isEmpty();
            assertThat(cafe).isNotBlank();
        }
    }

    @Test
    void ranksTitleMatchesAheadOfDescriptionMatches() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            model(member, "title=" + enc("Holder") + "&description=" + enc("fits a widget"));
            model(member, "title=" + enc("Widget stand"));
            assertThat(search(member, "widget")).containsExactly("Widget stand", "Holder");
        }
    }

    @Test
    void staysCurrentAfterEditsTagChangesUploadsAndDeletions() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var id = model(member, "title=Alpha");
            assertThat(search(member, "alpha")).containsExactly("Alpha");

            read(write(member, "PUT", "/api/v1/models/" + id, "title=Bravo&description=" + enc("holds screws")), 200);
            assertThat(search(member, "alpha")).isEmpty();
            assertThat(search(member, "bravo")).containsExactly("Bravo");
            assertThat(search(member, "screws")).containsExactly("Bravo");

            var tag = label(member, "tags", "oldname");
            write(member, "PUT", "/api/v1/models/" + id + "/tags/" + tag, null);
            assertThat(search(member, "oldname")).containsExactly("Bravo");
            read(write(member, "PUT", "/api/v1/tags/" + tag, "name=newname"), 200);
            assertThat(search(member, "oldname")).isEmpty();
            assertThat(search(member, "newname")).containsExactly("Bravo");
            write(member, "DELETE", "/api/v1/models/" + id + "/tags/" + tag, null);
            assertThat(search(member, "newname")).isEmpty();

            write(member, "PUT", "/api/v1/models/" + id + "/tags/" + tag, null);
            assertThat(search(member, "newname")).containsExactly("Bravo");
            write(member, "DELETE", "/api/v1/tags/" + tag, null);
            assertThat(search(member, "newname")).isEmpty();

            var collection = label(member, "collections", "shelf");
            write(member, "PUT", "/api/v1/models/" + id + "/collections/" + collection, null);
            assertThat(search(member, "shelf")).isEmpty();

            attach(member, id, "bracket.obj");
            assertThat(search(member, "bracket")).containsExactly("Bravo");

            assertThat(write(member, "DELETE", "/api/v1/models/" + id, null).statusCode()).isEqualTo(204);
            assertThat(search(member, "bravo")).isEmpty();
            assertThat(search(member, "bracket")).isEmpty();
            assertThat(driftedModels()).isEmpty();
        }
    }

    @Test
    void neverReturnsAnotherAccountsModels() throws Exception {
        try (var admin = browser(); var owner = member(admin); var other = member(admin)) {
            model(owner, "title=" + enc("Zeppelin secret"));
            model(other, "title=" + enc("Zeppelin public"));
            assertThat(search(owner, "zeppelin")).containsExactly("Zeppelin secret");
            assertThat(search(other, "zeppelin")).containsExactly("Zeppelin public");
            assertThat(search(admin, "zeppelin")).isEmpty();
            assertProblem(get(browser(), "/api/v1/models?q=zeppelin"), 401, "authentication_required");
        }
    }

    @Test
    void treatsHostileSearchTextAsPlainWords() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            model(member, "title=" + enc("Robot arm"));
            for (var text : List.of("\"unbalanced", "AND OR NOT", "*", "NEAR(a b)", "title:robot", "robot -arm", "(", "a'b; DROP TABLE models",
                    "^robot", "robot*", "\\", "%00", "tags : x", "{title}: arm")) {
                var response = get(member, "/api/v1/models?q=" + enc(text));
                assertThat(response.statusCode()).as("Query %s: %s", text, response.body()).isEqualTo(200);
            }
            // Column filters are not honored: "title" is just another required word.
            assertThat(search(member, "title:robot")).isEmpty();
            assertThat(search(member, "robot -arm")).containsExactly("Robot arm");
            assertThat(search(member, "!!! ???")).isEmpty();
            assertThat(read(get(member, "/api/v1/models?q=" + enc("!!!")), 200).path("hasMore").asBoolean()).isFalse();
            assertThat(search(member, "   ")).containsExactly("Robot arm");
            assertProblem(get(member, "/api/v1/models?q=" + "a".repeat(201)), 400, "invalid_search");
            assertThat(search(member, "robot ".repeat(30))).containsExactly("Robot arm");
        }
    }

    @Test
    void pagesThroughResultsAndRemainsConsistentWithTheSourceData() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            for (int index = 0; index < 5; index++) {
                model(member, "title=Sprocket+" + index);
            }
            var first = read(get(member, "/api/v1/models?q=sprocket&size=2&page=0"), 200);
            assertThat(first.path("items")).hasSize(2);
            assertThat(first.path("hasMore").asBoolean()).isTrue();
            var last = read(get(member, "/api/v1/models?q=sprocket&size=2&page=2"), 200);
            assertThat(last.path("items")).hasSize(1);
            assertThat(last.path("hasMore").asBoolean()).isFalse();
            var ids = Set.of(first.path("items").get(0).path("id").asString(), first.path("items").get(1).path("id").asString(),
                    last.path("items").get(0).path("id").asString());
            assertThat(ids).hasSize(3);
            assertProblem(get(member, "/api/v1/models?q=sprocket&size=51"), 400, "invalid_page");
            assertThat(driftedModels()).isEmpty();
        }
    }

    /** Models whose indexed text differs from what the source view says it should be. */
    private List<String> driftedModels() {
        var indexed = database.fetch("""
                SELECT d.model_id, f.title, f.description, f.tags, f.filenames FROM model_search f
                JOIN model_search_docs d ON d.doc_id = f.rowid""").stream()
                .map(row -> row.formatCSV()).collect(Collectors.toSet());
        var expected = database.fetch("""
                SELECT s.model_id, s.title, s.description, s.tags, s.filenames FROM model_search_source s""").stream()
                .map(row -> row.formatCSV()).collect(Collectors.toSet());
        var missing = expected.stream().filter(row -> !indexed.contains(row)).toList();
        var extra = indexed.stream().filter(row -> !expected.contains(row)).toList();
        return java.util.stream.Stream.concat(missing.stream(), extra.stream()).toList();
    }

    private List<String> search(HttpClient client, String text) throws Exception {
        return read(get(client, "/api/v1/models?q=" + enc(text)), 200).path("items").valueStream()
                .map(item -> item.path("title").asString()).toList();
    }

    private void attach(HttpClient client, String modelId, String path) throws Exception {
        var draft = read(get(client, "/api/v1/models/" + modelId), 200).path("draftId").asString();
        var request = request("/api/v1/models/" + modelId + "/drafts/" + draft + "/files/" + UUID.randomUUID())
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .header("X-Printory-Path", enc(path)).header("X-CSRF-TOKEN", csrf(client))
                .PUT(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString("--" + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                                + "Content-Type: application/octet-stream\r\n\r\n"),
                        HttpRequest.BodyPublishers.ofByteArray(new byte[]{1, 2, 3}),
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

    private String model(HttpClient client, String fields) throws Exception {
        return read(write(client, "POST", "/api/v1/models", fields), 201).path("id").asString();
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
        var name = "search-" + UUID.randomUUID().toString().substring(0, 8);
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
