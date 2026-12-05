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

import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.REVISIONS;
import static org.assertj.core.api.Assertions.assertThat;

class ModelLibraryTest extends HttpIntegrationTest {

    private static final String MODELS_API = "/api/v1/models";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private DSLContext database;

    @Test
    void managesModelMetadataAndAnInitialDraftOnlyForItsOwner() throws Exception {
        try (var admin = browser(); var owner = browser(); var stranger = browser()) {
            assertProblem(get(owner, MODELS_API), 401, "authentication_required");
            assertThat(submit(admin, SETUP, CREDENTIALS).statusCode()).isEqualTo(201);
            assertThat(submit(admin, LOGIN, CREDENTIALS).statusCode()).isEqualTo(204);
            createMember(admin, owner, "model-owner");
            createMember(admin, stranger, "other-member");

            assertThat(read(get(owner, MODELS_API), 200).path("items").isEmpty()).isTrue();
            assertProblem(submit(owner, MODELS_API, "title=+"), 400, "invalid_model_metadata");
            assertProblem(submit(owner, MODELS_API, "title=Gear&sourceUrl=javascript%3Aalert%281%29"),
                    400, "invalid_model_metadata");
            assertProblem(get(owner, MODELS_API + "?page=-1"), 400, "invalid_page");
            assertProblem(get(owner, MODELS_API + "?size=0"), 400, "invalid_page");
            assertProblem(get(owner, MODELS_API + "?size=51"), 400, "invalid_page");

            var adminId = read(get(admin, ME), 200).path("id").asString();
            var ownerId = read(get(owner, ME), 200).path("id").asString();
            var model = read(submit(owner, MODELS_API,
                    "title=Gear&author=Local+maker&license=MIT&sourceUrl=https%3A%2F%2Fexample.invalid%2Fgear&ownerId=" + adminId), 201);
            var id = model.path("id").asString();
            var draft = model.path("draftId").asString();
            var modelPath = MODELS_API + "/" + id;
            assertThat(UUID.fromString(draft)).isNotNull();
            assertThat(model.path("author").asString()).isEqualTo("Local maker");
            assertThat(model.path("license").asString()).isEqualTo("MIT");
            assertThat(model.path("sourceUrl").asString()).isEqualTo("https://example.invalid/gear");
            assertThat(database.select(MODELS.OWNER_ID).from(MODELS).where(MODELS.ID.eq(id)).fetchSingle().value1())
                    .isEqualTo(ownerId);
            var savedDraft = database.select(REVISIONS.ID, REVISIONS.STATE).from(REVISIONS)
                    .where(REVISIONS.MODEL_ID.eq(id)).fetchSingle();
            assertThat(savedDraft.value1()).isEqualTo(draft);
            assertThat(savedDraft.value2()).isEqualTo("DRAFT");

            for (var other : new HttpClient[]{admin, stranger}) {
                assertThat(read(get(other, MODELS_API), 200).path("items").isEmpty()).isTrue();
                assertProblem(get(other, modelPath), 404, "model_not_found");
                assertProblem(write(other, "PUT", modelPath, "title=Hidden"), 404, "model_not_found");
                assertProblem(write(other, "DELETE", modelPath, ""), 404, "model_not_found");
            }

            var second = read(submit(owner, MODELS_API, "title=Bracket"), 201).path("id").asString();
            var firstPage = read(get(owner, MODELS_API + "?size=1"), 200);
            var secondPage = read(get(owner, MODELS_API + "?page=1&size=1"), 200);
            assertThat(firstPage.path("hasMore").asBoolean()).isTrue();
            assertThat(secondPage.path("hasMore").asBoolean()).isFalse();
            assertThat(firstPage.path("items").get(0).path("id").asString())
                    .isNotEqualTo(secondPage.path("items").get(0).path("id").asString());

            assertProblem(send(owner, request(modelPath).DELETE().build()), 403, "csrf_validation_failed");
            var updated = read(write(owner, "PUT", modelPath, "title=Updated+Gear&description=Notes"), 200);
            assertThat(updated.path("title").asString()).isEqualTo("Updated Gear");
            assertThat(updated.path("description").asString()).isEqualTo("Notes");
            assertThat(updated.path("draftId").asString()).isEqualTo(draft);
            assertThat(updated.path("createdAt").asLong()).isEqualTo(model.path("createdAt").asLong());
            assertThat(read(get(owner, modelPath), 200)).isEqualTo(updated);

            assertThat(write(owner, "DELETE", modelPath, "").statusCode()).isEqualTo(204);
            assertProblem(get(owner, modelPath), 404, "model_not_found");
            assertThat(database.fetchCount(REVISIONS.where(REVISIONS.MODEL_ID.eq(id)))).isZero();
            assertThat(database.fetchCount(REVISIONS.where(REVISIONS.MODEL_ID.eq(second)))).isEqualTo(1);

            // Seed a published revision to verify the library keeps models without an active draft visible.
            assertThat(database.update(REVISIONS).set(REVISIONS.STATE, "PUBLISHED")
                    .where(REVISIONS.MODEL_ID.eq(second)).execute()).isEqualTo(1);
            var published = read(get(owner, MODELS_API + "/" + second), 200);
            assertThat(published.path("draftId").isNull()).isTrue();
            assertThat(read(get(owner, MODELS_API), 200).path("items").get(0)).isEqualTo(published);
            assertProblem(get(admin, MODELS_API + "/" + second), 404, "model_not_found");
        }
    }

    private void createMember(HttpClient admin, HttpClient member, String username) throws Exception {
        var credentials = "username=" + username + "&password=" + PASSWORD;
        assertThat(submit(admin, "/api/v1/admin/accounts", credentials + "&role=USER").statusCode()).isEqualTo(201);
        assertThat(submit(member, LOGIN, credentials).statusCode()).isEqualTo(204);
    }

    private HttpResponse<String> submit(HttpClient client, String path, String fields) throws Exception {
        return send(client, post(path, csrf(client), fields));
    }

    private HttpResponse<String> write(HttpClient client, String method, String path, String fields) throws Exception {
        return send(client, request(path).header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-CSRF-TOKEN", csrf(client)).method(method, HttpRequest.BodyPublishers.ofString(fields)).build());
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
