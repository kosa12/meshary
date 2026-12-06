package io.meshary.auth;

import io.meshary.HttpIntegrationTest;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MeshColorTest extends HttpIntegrationTest {

    private static final tools.jackson.databind.json.JsonMapper JSON = new tools.jackson.databind.json.JsonMapper();
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String COLOR = "/api/v1/me/mesh-color";

    private String color(java.net.http.HttpClient client) throws Exception {
        return JSON.readTree(get(client, ME).body()).path("meshColor").asString();
    }

    @Test
    void eachAccountKeepsItsOwnMeshColorAcrossSignInsAndRejectsBadValues() throws Exception {
        try (var admin = browser(); var again = browser(); var member = browser(); var anonymous = browser()) {
            assertProblem(send(anonymous, post(COLOR, csrf(anonymous), "color=%23112233")), 401, "authentication_required");
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(color(admin)).isEqualTo("#fbfcfb");

            assertThat(send(admin, post(COLOR, csrf(admin), "color=%23A1B2C3")).statusCode()).isEqualTo(204);
            assertThat(color(admin)).isEqualTo("#a1b2c3");
            for (var bad : new String[] {"red", "%23abc", "%23gggggg", "%2312345678", "", "%23112233%3Bx"}) {
                assertProblem(send(admin, post(COLOR, csrf(admin), "color=" + bad)), 400, "invalid_mesh_color");
            }
            assertThat(color(admin)).isEqualTo("#a1b2c3");

            // A new browser session of the same account sees it; another account keeps the default.
            assertThat(send(again, post(LOGIN, csrf(again), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(color(again)).isEqualTo("#a1b2c3");
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin),
                    "username=colorist&password=" + PASSWORD + "&role=USER")).statusCode()).isEqualTo(201);
            assertThat(send(member, post(LOGIN, csrf(member), "username=colorist&password=" + PASSWORD)).statusCode())
                    .isEqualTo(204);
            assertThat(color(member)).isEqualTo("#fbfcfb");
        }
    }
}
