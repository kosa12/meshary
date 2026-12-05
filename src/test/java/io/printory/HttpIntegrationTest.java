package io.printory;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;

import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
public abstract class HttpIntegrationTest {

    protected static final String PASSWORD = "fixture-password-for-test";
    protected static final String CREDENTIALS = "username=Owner&password=" + PASSWORD;
    protected static final String SETUP = "/api/v1/setup";
    protected static final String ME = "/api/v1/me";

    private static final JsonMapper JSON = new JsonMapper();

    @TempDir
    protected static Path dataDir;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("printory.data-dir", dataDir::toString);
    }

    @LocalServerPort
    private int port;

    protected static HttpClient browser() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    }

    protected String csrf(HttpClient client) throws Exception {
        var response = get(client, "/api/v1/auth/csrf");
        assertThat(response.statusCode()).isEqualTo(200);
        return JSON.readTree(response.body()).path("token").asString();
    }

    protected HttpRequest post(String path, String token, String fields) {
        var request = request(path).header("Content-Type", "application/x-www-form-urlencoded");
        if (token != null) {
            request.header("X-CSRF-TOKEN", token);
        }
        return request.POST(HttpRequest.BodyPublishers.ofString(fields)).build();
    }

    protected HttpResponse<String> get(HttpClient client, String path) throws IOException, InterruptedException {
        return send(client, request(path).build());
    }

    protected static HttpResponse<String> send(HttpClient client, HttpRequest request)
            throws IOException, InterruptedException {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    protected static JsonNode assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
        var problem = JSON.readTree(response.body());
        assertThat(problem.path("status").asInt()).isEqualTo(status);
        assertThat(problem.path("code").asString()).isEqualTo(code);
        assertThat(problem.path("detail").asString()).isNotBlank();
        return problem;
    }

    protected HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(5));
    }
}
