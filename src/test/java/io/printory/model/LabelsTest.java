package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class LabelsTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();

    @DynamicPropertySource
    static void limit(DynamicPropertyRegistry registry) {
        registry.add("printory.labels.max-per-kind", () -> 5);
    }

    @Test
    void createsRenamesAndDeletesLabelsWithConsistentNormalization() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var created = read(write(member, "POST", "/api/v1/collections", "name=" + enc("  Robots   &  Bots ")), 201);
            assertThat(created.path("name").asString()).isEqualTo("Robots & Bots");
            assertThat(created.path("modelCount").asInt()).isZero();
            for (var duplicate : List.of("robots & bots", "ROBOTS &\tBOTS", "ＲＯＢＯＴＳ & bots")) {
                assertProblem(write(member, "POST", "/api/v1/collections", "name=" + enc(duplicate)), 409, "label_name_taken");
            }
            read(write(member, "POST", "/api/v1/tags", "name=" + enc("robots & bots")), 201);
            for (var invalid : List.of("name=", "name=%20%20", "name=" + "x".repeat(51), "name=a%01b", "other=1")) {
                assertProblem(write(member, "POST", "/api/v1/collections", invalid), 400, "invalid_label_name");
            }
            read(write(member, "POST", "/api/v1/collections", "name=" + "x".repeat(50)), 201);

            var other = read(write(member, "POST", "/api/v1/collections", "name=Anchors"), 201).path("id").asString();
            assertProblem(write(member, "PUT", "/api/v1/collections/" + other, "name=robots+%26+bots"), 409, "label_name_taken");
            assertThat(read(write(member, "PUT", "/api/v1/collections/" + other, "name=ANCHORS"), 200).path("name").asString())
                    .isEqualTo("ANCHORS");
            assertProblem(write(member, "PUT", "/api/v1/collections/" + UUID.randomUUID(), "name=Nothing"), 404, "label_not_found");
            assertProblem(write(member, "PUT", "/api/v1/tags/" + other, "name=Wrong+kind"), 404, "label_not_found");

            var names = read(get(member, "/api/v1/collections"), 200).valueStream().map(item -> item.path("name").asString()).toList();
            assertThat(names).containsExactly("ANCHORS", "Robots & Bots", "x".repeat(50));
            assertThat(write(member, "DELETE", "/api/v1/collections/" + other, null).statusCode()).isEqualTo(204);
            assertProblem(write(member, "DELETE", "/api/v1/collections/" + other, null), 404, "label_not_found");
            assertThat(read(get(member, "/api/v1/tags"), 200)).hasSize(1);
        }
    }

    @Test
    void boundsTheNumberOfLabelsPerKindAndOwner() throws Exception {
        try (var admin = browser(); var member = member(admin); var neighbour = member(admin)) {
            for (int index = 0; index < 5; index++) {
                read(write(member, "POST", "/api/v1/tags", "name=tag-" + index), 201);
            }
            assertProblem(write(member, "POST", "/api/v1/tags", "name=tag-5"), 409, "label_limit_reached");
            read(write(member, "POST", "/api/v1/collections", "name=still-allowed"), 201);
            read(write(neighbour, "POST", "/api/v1/tags", "name=tag-0"), 201);
        }
    }

    @Test
    void assignsLabelsToModelsAndKeepsModelsWhenLabelsAreDeleted() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var first = model(member, "First");
            var second = model(member, "Second");
            var alpha = label(member, "collections", "Alpha");
            var beta = label(member, "collections", "Beta");
            var tag = label(member, "tags", "printed");

            for (var path : List.of("/collections/" + beta, "/collections/" + alpha, "/tags/" + tag)) {
                assertThat(write(member, "PUT", "/api/v1/models/" + first + path, null).statusCode()).isEqualTo(204);
            }
            assertThat(write(member, "PUT", "/api/v1/models/" + first + "/collections/" + alpha, null).statusCode()).isEqualTo(204);
            assertThat(write(member, "PUT", "/api/v1/models/" + second + "/collections/" + alpha, null).statusCode()).isEqualTo(204);
            assertProblem(write(member, "PUT", "/api/v1/models/" + first + "/collections/" + tag, null), 404, "label_not_found");
            assertProblem(write(member, "PUT", "/api/v1/models/" + first + "/tags/" + alpha, null), 404, "label_not_found");

            var card = read(get(member, "/api/v1/models/" + first), 200);
            assertThat(names(card.path("collections"))).containsExactly("Alpha", "Beta");
            assertThat(names(card.path("tags"))).containsExactly("printed");
            var listed = read(get(member, "/api/v1/models"), 200).path("items");
            assertThat(listed).hasSize(2);
            assertThat(read(get(member, "/api/v1/collections"), 200).valueStream()
                    .filter(item -> item.path("id").asString().equals(alpha)).findFirst().orElseThrow().path("modelCount").asInt())
                    .isEqualTo(2);

            read(write(member, "PUT", "/api/v1/collections/" + alpha, "name=Renamed"), 200);
            assertThat(names(read(get(member, "/api/v1/models/" + second), 200).path("collections"))).containsExactly("Renamed");

            assertThat(write(member, "DELETE", "/api/v1/models/" + first + "/collections/" + beta, null).statusCode()).isEqualTo(204);
            assertThat(write(member, "DELETE", "/api/v1/models/" + first + "/collections/" + beta, null).statusCode()).isEqualTo(204);
            assertThat(names(read(get(member, "/api/v1/models/" + first), 200).path("collections"))).containsExactly("Renamed");

            assertThat(write(member, "DELETE", "/api/v1/collections/" + alpha, null).statusCode()).isEqualTo(204);
            assertThat(read(get(member, "/api/v1/models/" + first), 200).path("collections")).isEmpty();
            assertThat(read(get(member, "/api/v1/models/" + second), 200).path("title").asString()).isEqualTo("Second");

            assertThat(write(member, "DELETE", "/api/v1/models/" + first, null).statusCode()).isEqualTo(204);
            assertThat(read(get(member, "/api/v1/tags"), 200).get(0).path("modelCount").asInt()).isZero();
        }
    }

    @Test
    void keepsLabelsPrivateToTheirOwner() throws Exception {
        try (var admin = browser(); var owner = member(admin); var intruder = member(admin); var anonymous = browser()) {
            var model = model(owner, "Private");
            var label = label(owner, "tags", "secret");
            var intruderModel = model(intruder, "Other");
            var intruderLabel = label(intruder, "tags", "mine");
            assertThat(write(owner, "PUT", "/api/v1/models/" + model + "/tags/" + label, null).statusCode()).isEqualTo(204);

            for (var other : List.of(intruder, admin)) {
                assertThat(names(read(get(other, "/api/v1/tags"), 200))).doesNotContain("secret");
                assertProblem(write(other, "PUT", "/api/v1/tags/" + label, "name=taken"), 404, "label_not_found");
                assertProblem(write(other, "DELETE", "/api/v1/tags/" + label, null), 404, "label_not_found");
                assertProblem(write(other, "PUT", "/api/v1/models/" + model + "/tags/" + label, null), 404, "label_not_found");
                assertProblem(write(other, "DELETE", "/api/v1/models/" + model + "/tags/" + label, null), 404, "label_not_found");
            }
            assertProblem(write(intruder, "PUT", "/api/v1/models/" + intruderModel + "/tags/" + label, null), 404, "label_not_found");
            assertProblem(write(intruder, "PUT", "/api/v1/models/" + model + "/tags/" + intruderLabel, null), 404, "label_not_found");
            assertProblem(get(anonymous, "/api/v1/tags"), 401, "authentication_required");
            assertProblem(send(owner, request("/api/v1/tags").header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("name=nope")).build()), 403, "csrf_validation_failed");

            assertThat(names(read(get(owner, "/api/v1/models/" + model), 200).path("tags"))).containsExactly("secret");
            assertThat(read(get(intruder, "/api/v1/models/" + intruderModel), 200).path("tags")).isEmpty();
        }
    }

    @Test
    void concurrentCreationOfTheSameNameCreatesOneLabel() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var tokens = csrf(member);
            var attempts = IntStream.range(0, 6).mapToObj(_ -> CompletableFuture.supplyAsync(() -> {
                try {
                    return send(member, post("/api/v1/tags", tokens, "name=Same+Name")).statusCode();
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            })).toList();
            var statuses = attempts.stream().map(CompletableFuture::join).toList();
            assertThat(statuses).containsOnly(201, 409);
            assertThat(statuses.stream().filter(status -> status == 201)).hasSize(1);
            assertThat(read(get(member, "/api/v1/tags"), 200)).hasSize(1);
        }
    }

    private static List<String> names(JsonNode array) {
        return array.valueStream().map(item -> item.path("name").asString()).toList();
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
        if (send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode() != 204) {
            // The administrator session from an earlier call is still valid.
            assertThat(get(admin, ME).statusCode()).isEqualTo(200);
        }
        var name = "label-" + UUID.randomUUID().toString().substring(0, 8);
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
