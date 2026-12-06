package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Every owner-scoped endpoint, called by another administrator and by another user, must behave as if the data did not exist. */
class OwnerIsolationTest extends HttpIntegrationTest {

    private static final String API = "/api/v1";
    private static final String LOGIN = API + "/auth/login";
    private static final String BOUNDARY = "isolation-test";
    private static final JsonMapper JSON = new JsonMapper();

    private record Call(String method, String path, String contentType, byte[] body) {
        Call(String method, String path, String fields) {
            this(method, path, "application/x-www-form-urlencoded", fields == null ? new byte[0] : fields.getBytes());
        }
    }

    @Test
    void otherAccountsCannotReadOrChangeAnotherOwnersLibrary() throws Exception {
        try (var root = browser(); var alice = browser(); var mallory = browser()) {
            assertThat(send(root, post(SETUP, csrf(root), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(root, post(LOGIN, csrf(root), CREDENTIALS)).statusCode()).isEqualTo(204);
            for (var name : List.of("alice", "mallory")) {
                assertThat(send(root, post(API + "/admin/accounts", csrf(root),
                        "username=" + name + "&password=" + PASSWORD + "&role=USER")).statusCode()).isEqualTo(201);
            }
            for (var entry : List.of(alice, mallory)) {
                var name = entry == alice ? "alice" : "mallory";
                assertThat(send(entry, post(LOGIN, csrf(entry), "username=" + name + "&password=" + PASSWORD)).statusCode())
                        .isEqualTo(204);
            }

            // Alice owns a model with a draft file, a collection, a tag, a favorite and a thumbnail.
            var model = json(send(alice, post(API + "/models", csrf(alice), "title=Private%20gear")), 201);
            var modelId = model.path("id").asString();
            var draftId = model.path("draftId").asString();
            var fileId = UUID.randomUUID().toString();
            var folder = API + "/models/" + modelId + "/drafts/" + draftId + "/files";
            assertThat(send(alice, upload(folder + "/" + fileId, csrf(alice), "gear.stl", new byte[] {1, 2, 3})).statusCode())
                    .isEqualTo(201);
            var collection = json(send(alice, post(API + "/collections", csrf(alice), "name=Secret%20set")), 201)
                    .path("id").asString();
            var tag = json(send(alice, post(API + "/tags", csrf(alice), "name=secret")), 201).path("id").asString();
            assertThat(send(alice, put(API + "/models/" + modelId + "/thumbnail", csrf(alice), "image/png", png())).statusCode())
                    .isEqualTo(200);

            var draftCalls = new ArrayList<Call>(List.of(
                    new Call("GET", folder, null),
                    new Call("GET", folder + "/" + fileId, null),
                    new Call("DELETE", folder + "/" + fileId, null),
                    new Call("PUT", folder + "/" + fileId + "/metadata", "application/json",
                            "{\"status\":\"failed\",\"parserVersion\":1,\"error\":\"x\"}".getBytes()),
                    upload(folder + "/" + UUID.randomUUID())));
            var calls = new ArrayList<Call>(List.of(
                    new Call("GET", API + "/models/" + modelId, null),
                    new Call("PUT", API + "/models/" + modelId, "title=Hijacked"),
                    new Call("PUT", API + "/models/" + modelId + "/favorite", null),
                    new Call("DELETE", API + "/models/" + modelId + "/favorite", null),
                    new Call("DELETE", API + "/models/" + modelId, null),
                    new Call("GET", API + "/models/" + modelId + "/thumbnail", null),
                    new Call("PUT", API + "/models/" + modelId + "/thumbnail", "image/png", png()),
                    new Call("GET", API + "/models/" + modelId + "/revisions", null),
                    new Call("POST", API + "/models/" + modelId + "/drafts", null),
                    new Call("POST", API + "/models/" + modelId + "/drafts/" + draftId + "/publish", "changelog=stolen"),
                    new Call("PUT", API + "/models/" + modelId + "/collections/" + collection, null),
                    new Call("PUT", API + "/models/" + modelId + "/tags/" + tag, null),
                    new Call("DELETE", API + "/models/" + modelId + "/collections/" + collection, null),
                    new Call("PUT", API + "/collections/" + collection, "name=Renamed"),
                    new Call("DELETE", API + "/collections/" + collection, null),
                    new Call("PUT", API + "/tags/" + tag, "name=renamed"),
                    new Call("DELETE", API + "/tags/" + tag, null)));
            calls.addAll(draftCalls);

            for (var intruder : List.of(root, mallory)) {
                for (var call : calls) {
                    var response = send(intruder, request(call, csrf(intruder)));
                    assertThat(response.statusCode()).as("%s %s", call.method(), call.path()).isEqualTo(404);
                    assertThat(response.body()).as("%s %s", call.method(), call.path()).doesNotContain("Private gear", "gear.stl");
                }
                // The intruder's own views show nothing of Alice's data.
                var library = JSON.readTree(get(intruder, API + "/models").body());
                assertThat(library.path("items").size()).isZero();
                assertThat(get(intruder, API + "/collections").body()).isEqualTo("[]");
                assertThat(get(intruder, API + "/tags").body()).isEqualTo("[]");
                // The intruder cannot attach Alice's labels to the intruder's own model, nor name Alice's model in a bulk request.
                var own = json(send(intruder, post(API + "/models", csrf(intruder), "title=Mine")), 201);
                assertThat(send(intruder, request(new Call("PUT", API + "/models/" + own.path("id").asString()
                        + "/tags/" + tag, null), csrf(intruder))).statusCode()).isEqualTo(404);
                var bulk = send(intruder, post(API + "/models/bulk", csrf(intruder),
                        "action=delete&ids=" + modelId + "&ids=" + own.path("id").asString()));
                assertThat(bulk.body()).doesNotContain("Private gear");
                assertThat(bulk.statusCode()).isIn(200, 400, 404);
            }

            // Alice's data is untouched, and she can publish and then read her revision; nobody else can.
            var kept = json(get(alice, API + "/models/" + modelId), 200);
            assertThat(kept.path("title").asString()).isEqualTo("Private gear");
            assertThat(kept.path("favorite").asBoolean()).isFalse();
            assertThat(JSON.readTree(get(alice, folder).body()).size()).isEqualTo(1);
            assertThat(JSON.readTree(get(alice, API + "/collections").body()).size()).isEqualTo(1);
            assertThat(JSON.readTree(get(alice, API + "/tags").body()).size()).isEqualTo(1);
            var published = json(send(alice, post(API + "/models/" + modelId + "/drafts/" + draftId + "/publish", csrf(alice),
                    "changelog=first")), 201);
            var revision = API + "/models/" + modelId + "/revisions/" + published.path("id").asString();
            assertThat(get(alice, revision + "/files").statusCode()).isEqualTo(200);
            for (var intruder : List.of(root, mallory)) {
                for (var call : List.of(
                        new Call("GET", API + "/models/" + modelId + "/revisions", null),
                        new Call("GET", revision + "/files", null),
                        new Call("GET", revision + "/files/" + fileId, null),
                        new Call("PUT", revision + "/current", null))) {
                    assertThat(send(intruder, request(call, csrf(intruder))).statusCode())
                            .as("%s %s", call.method(), call.path()).isEqualTo(404);
                }
            }
        }
    }

    private HttpRequest request(Call call, String token) {
        var builder = request(call.path()).header("X-CSRF-TOKEN", token);
        if (call.body().length > 0) {
            builder.header("Content-Type", call.contentType());
        }
        return builder.method(call.method(), HttpRequest.BodyPublishers.ofByteArray(call.body())).build();
    }

    private static Call upload(String path) {
        var call = multipart(new byte[] {9});
        return new Call("PUT", path, call.contentType(), call.body());
    }

    private static Call multipart(byte[] bytes) {
        var body = new ByteArrayOutputStream();
        body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes());
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes());
        return new Call("PUT", null, "multipart/form-data; boundary=" + BOUNDARY, body.toByteArray());
    }

    private HttpRequest upload(String path, String token, String name, byte[] bytes) {
        var call = multipart(bytes);
        return request(path).header("Content-Type", call.contentType()).header("X-Meshary-Path", name)
                .header("X-CSRF-TOKEN", token).PUT(HttpRequest.BodyPublishers.ofByteArray(call.body())).build();
    }

    private HttpRequest put(String path, String token, String type, byte[] body) {
        return request(path).header("Content-Type", type).header("X-CSRF-TOKEN", token)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build();
    }

    private static byte[] png() throws Exception {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private static JsonNode json(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
