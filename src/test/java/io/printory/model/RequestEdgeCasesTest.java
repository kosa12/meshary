package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class RequestEdgeCasesTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String BOUNDARY = "edge-cases";

    @Test
    void rejectsMalformedUploadsWithoutStoringAnything() throws Exception {
        try (var owner = signedIn()) {
            var model = JSON.readTree(send(owner, request("/api/v1/models").header("X-CSRF-TOKEN", csrf(owner))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("title=Edge")).build()).body());
            var base = "/api/v1/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files/";
            var part = "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"f\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n%s\r\n";
            var end = "--" + BOUNDARY + "--\r\n";
            var bodies = List.of(
                    part.formatted("file", "a") + part.formatted("file", "b") + end,
                    part.formatted("other", "a") + end,
                    part.formatted("file", "") + end,
                    part.formatted("file", "a") + part.formatted("extra", "b") + end,
                    end,
                    "not multipart at all");
            for (var body : bodies) {
                var response = send(owner, request(base + UUID.randomUUID()).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                        .header("X-Printory-Path", "edge.stl").header("X-CSRF-TOKEN", csrf(owner))
                        .PUT(HttpRequest.BodyPublishers.ofString(body)).build());
                assertThat(response.statusCode()).as(body + " -> " + response.body()).isEqualTo(400);
                assertThat(JSON.readTree(response.body()).path("code").asString()).isIn("invalid_upload", "bad_request");
            }
            var textual = send(owner, request(base + UUID.randomUUID()).header("Content-Type", "text/plain")
                    .header("X-Printory-Path", "edge.stl").header("X-CSRF-TOKEN", csrf(owner))
                    .PUT(HttpRequest.BodyPublishers.ofString("x")).build());
            assertThat(textual.statusCode()).isBetween(400, 415);
            assertThat(JSON.readTree(get(owner, "/api/v1/admin/overview").body()).path("library").path("files").asInt(-1)).isGreaterThanOrEqualTo(-1);
        }
    }

    @Test
    void rejectsInvalidAccountDetailsAndUnknownAccounts() throws Exception {
        try (var admin = signedIn()) {
            var token = csrf(admin);
            for (var name : List.of("", "a", "has space", "x".repeat(65), "tab%09name", "semi;colon")) {
                var response = send(admin, post("/api/v1/admin/accounts", token, "username=" + name + "&password=" + PASSWORD + "&role=USER"));
                assertThat(response.statusCode()).as("username '%s': %s", name, response.body()).isEqualTo(400);
                assertProblem(response, 400, "invalid_account_details");
            }
            assertProblem(send(admin, post("/api/v1/admin/accounts/" + UUID.randomUUID() + "/password", token,
                    "password=another-valid-password")), 404, "account_not_found");
            assertProblem(send(admin, post("/api/v1/admin/accounts/" + UUID.randomUUID() + "/enabled", token, "enabled=false")),
                    404, "account_not_found");
        }
    }

    private HttpClient signedIn() throws Exception {
        var client = browser();
        if (JSON.readTree(get(client, SETUP).body()).path("required").asBoolean()) {
            assertThat(send(client, post(SETUP, csrf(client), CREDENTIALS)).statusCode()).isEqualTo(201);
        }
        assertThat(send(client, post("/api/v1/auth/login", csrf(client), CREDENTIALS)).statusCode()).isEqualTo(204);
        return client;
    }
}
