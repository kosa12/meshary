package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class ModelImportKeyTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();

    @Test
    void repeatingAnImportKeyReturnsTheSameModelInsteadOfCreatingASecondOne() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var first = create(member, "Robot arm", "key-1");
            assertThat(first.statusCode()).isEqualTo(201);
            var again = create(member, "A different title", "key-1");
            assertThat(again.statusCode()).isEqualTo(200);
            var original = JSON.readTree(first.body());
            var repeated = JSON.readTree(again.body());
            assertThat(repeated.path("id").asString()).isEqualTo(original.path("id").asString());
            assertThat(repeated.path("draftId").asString()).isEqualTo(original.path("draftId").asString());
            assertThat(repeated.path("title").asString()).isEqualTo("Robot arm");

            assertThat(create(member, "Another", "key-2").statusCode()).isEqualTo(201);
            assertThat(create(member, "No key", null).statusCode()).isEqualTo(201);
            assertThat(create(member, "No key", null).statusCode()).isEqualTo(201);
            assertThat(create(member, "Blank key", "  ").statusCode()).isEqualTo(201);
            assertThat(titles(member, "q=robot")).containsExactly("Robot arm");
        }
    }

    @Test
    void keysArePrivateToTheirOwnerAndFollowTheModelWhenItIsDeleted() throws Exception {
        try (var admin = browser(); var owner = member(admin); var other = member(admin)) {
            var mine = JSON.readTree(create(owner, "Mine", "shared-key").body()).path("id").asString();
            var theirs = create(other, "Theirs", "shared-key");
            assertThat(theirs.statusCode()).isEqualTo(201);
            assertThat(JSON.readTree(theirs.body()).path("id").asString()).isNotEqualTo(mine);

            assertThat(send(owner, request("/api/v1/models/" + mine).header("X-CSRF-TOKEN", csrf(owner)).DELETE().build()).statusCode())
                    .isEqualTo(204);
            var recreated = create(owner, "Mine again", "shared-key");
            assertThat(recreated.statusCode()).isEqualTo(201);
            assertThat(JSON.readTree(recreated.body()).path("title").asString()).isEqualTo("Mine again");
        }
    }

    @Test
    void rejectsMalformedKeysAndStillValidatesTheModel() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            for (var key : List.of("x".repeat(65), "has space", "semi;colon", "slash/key", "ünï")) {
                assertProblem(create(member, "Title", key), 400, "invalid_model_metadata");
            }
            assertThat(create(member, "Longest key", "k".repeat(64)).statusCode()).isEqualTo(201);
            assertProblem(create(member, " ", "valid-key"), 400, "invalid_model_metadata");
            assertThat(create(member, "Now valid", "valid-key").statusCode()).isEqualTo(201);
        }
    }

    @Test
    void concurrentRequestsWithOneKeyCreateOneModel() throws Exception {
        try (var admin = browser(); var member = member(admin)) {
            var token = csrf(member);
            var attempts = IntStream.range(0, 6).mapToObj(_ -> CompletableFuture.supplyAsync(() -> {
                try {
                    return send(member, post("/api/v1/models", token, "title=Racer&importKey=race-key"));
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            })).toList().stream().map(CompletableFuture::join).toList();
            assertThat(attempts.stream().map(HttpResponse::statusCode)).containsOnly(201, 200);
            assertThat(attempts.stream().filter(response -> response.statusCode() == 201)).hasSize(1);
            assertThat(attempts.stream().map(response -> JSON.readTree(response.body()).path("id").asString()).distinct()).hasSize(1);
            assertThat(titles(member, "q=racer")).hasSize(1);
        }
    }

    private HttpResponse<String> create(HttpClient client, String title, String key) throws Exception {
        var fields = "title=" + URLEncoder.encode(title, UTF_8) + (key == null ? "" : "&importKey=" + URLEncoder.encode(key, UTF_8));
        return send(client, post("/api/v1/models", csrf(client), fields));
    }

    private List<String> titles(HttpClient client, String query) throws Exception {
        return JSON.readTree(get(client, "/api/v1/models?size=50&" + query).body()).path("items").valueStream()
                .map(item -> item.path("title").asString()).toList();
    }

    private HttpClient member(HttpClient admin) throws Exception {
        if (JSON.readTree(get(admin, SETUP).body()).path("required").asBoolean()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
        }
        if (get(admin, ME).statusCode() != 200) {
            assertThat(send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
        }
        var name = "import-" + UUID.randomUUID().toString().substring(0, 8);
        var fields = "username=" + name + "&password=" + PASSWORD;
        assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin), fields + "&role=USER")).statusCode()).isEqualTo(201);
        var client = browser();
        assertThat(send(client, post("/api/v1/auth/login", csrf(client), fields)).statusCode()).isEqualTo(204);
        return client;
    }
}
