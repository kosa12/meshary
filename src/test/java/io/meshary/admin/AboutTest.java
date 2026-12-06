package io.meshary.admin;

import io.meshary.HttpIntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AboutTest extends HttpIntegrationTest {

    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private ObjectProvider<BuildProperties> build;

    @Test
    void anySignedInAccountSeesTheVersionAndNobodyElseDoes() throws Exception {
        try (var admin = browser(); var member = browser(); var anonymous = browser()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post("/api/v1/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin), "username=member&password=" + PASSWORD + "&role=USER"))
                    .statusCode()).isEqualTo(201);
            assertThat(send(member, post("/api/v1/auth/login", csrf(member), "username=member&password=" + PASSWORD))
                    .statusCode()).isEqualTo(204);

            assertProblem(get(anonymous, "/api/v1/about"), 401, "authentication_required");
            var properties = build.getIfAvailable();
            var expected = properties == null ? "development" : properties.getVersion();
            for (var client : new java.net.http.HttpClient[] {admin, member}) {
                var response = get(client, "/api/v1/about");
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(JSON.readTree(response.body()).path("version").asString()).isEqualTo(expected);
            }
        }
    }
}
