package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import io.meshary.repository.SignInRepository;
import io.meshary.service.PersistentSignIns;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class PersistentSignInTest extends HttpIntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String LOGOUT = "/api/v1/auth/logout";
    private static final String COOKIE = PersistentSignIns.COOKIE;
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private SignInRepository signIns;

    @Test
    void aSignInOutlivesTheSessionUntilItExpiresIsRevokedOrTheAccountChanges() throws Exception {
        try (var admin = browser(); var member = browser(); var anonymous = browser()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            var login = send(admin, post(LOGIN, csrf(admin), CREDENTIALS));
            assertThat(login.statusCode()).isEqualTo(204);
            var cookie = login.headers().allValues("Set-Cookie").stream().filter(value -> value.startsWith(COOKIE + "=")).reduce((first, last) -> last).orElseThrow(); // the last one wins in a browser
            assertThat(cookie).contains("HttpOnly", "SameSite=Lax", "Path=/", "Max-Age=" + 180 * 24 * 3600);
            var token = cookie.substring(COOKIE.length() + 1, cookie.indexOf(';'));
            assertThat(token).hasSize(43);

            // Only a hash is stored.
            assertThat(signIns.find(PersistentSignIns.hash(token), 0)).isNotNull();
            assertThat(signIns.find(token, 0)).isNull();

            // A browser that lost its session (a restart, an idle timeout) is signed in again from the cookie alone.
            var restored = withToken(anonymous, ME, token);
            assertThat(restored.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(restored.body()).path("username").asString()).isEqualTo("owner");
            assertThat(restored.headers().allValues("Set-Cookie")).anyMatch(value -> value.startsWith("JSESSIONID="));

            // Anything else is refused, and an unusable token is cleared and forgotten.
            assertProblem(withToken(anonymous, ME, "not-a-token"), 401, "authentication_required");
            assertProblem(withToken(anonymous, ME, "x".repeat(200)), 401, "authentication_required");
            var expired = UUID.randomUUID().toString().replace("-", "") + "ab";
            var adminId = JSON.readTree(get(admin, ME).body()).path("id").asString();
            signIns.insert(PersistentSignIns.hash(expired), UUID.fromString(adminId), 0, System.currentTimeMillis() - 1000);
            var late = withToken(anonymous, ME, expired);
            assertProblem(late, 401, "authentication_required");
            assertThat(late.headers().allValues("Set-Cookie")).anyMatch(value -> value.startsWith(COOKIE + "=;") && value.contains("Max-Age=0"));

            // Disabling an account ends its sign-ins, and so does a password change.
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin), "username=member&password=" + PASSWORD + "&role=USER"))
                    .statusCode()).isEqualTo(201);
            var memberToken = tokenFrom(send(member, post(LOGIN, csrf(member), "username=member&password=" + PASSWORD)));
            assertThat(withToken(anonymous, ME, memberToken).statusCode()).isEqualTo(200);
            var memberId = JSON.readTree(get(member, ME).body()).path("id").asString();
            assertThat(send(member, post("/api/v1/me/password", csrf(member), "currentPassword=" + PASSWORD
                    + "&newPassword=another-fixture-password")).statusCode()).isEqualTo(204);
            assertProblem(withToken(anonymous, ME, memberToken), 401, "authentication_required");

            var again = tokenFrom(send(member, post(LOGIN, csrf(member), "username=member&password=another-fixture-password")));
            assertThat(withToken(anonymous, ME, again).statusCode()).isEqualTo(200);
            assertThat(send(admin, post("/api/v1/admin/accounts/" + memberId + "/enabled", csrf(admin), "enabled=false")).statusCode())
                    .isIn(200, 204);
            assertProblem(withToken(anonymous, ME, again), 401, "authentication_required");

            // Signing out forgets the token, in this browser and on the server.
            var out = send(admin, post(LOGOUT, csrf(admin), ""));
            assertThat(out.headers().firstValue("Clear-Site-Data")).contains("\"cache\"");
            assertThat(out.statusCode()).isEqualTo(204);
            assertThat(out.headers().allValues("Set-Cookie")).anyMatch(value -> value.startsWith(COOKIE + "=;"));
            assertProblem(withToken(anonymous, ME, token), 401, "authentication_required");
            assertThat(signIns.find(PersistentSignIns.hash(token), 0)).isNull();

            var next = tokenFrom(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)));
            var repeat = send(admin, post(LOGOUT, csrf(admin), "legacyCacheCleared=1"));
            assertThat(repeat.statusCode()).isEqualTo(204);
            assertThat(repeat.headers().firstValue("Clear-Site-Data")).isEmpty();
            assertProblem(get(admin, ME), 401, "authentication_required");
            assertProblem(withToken(anonymous, ME, next), 401, "authentication_required");
        }
    }

    private static String tokenFrom(HttpResponse<String> login) {
        assertThat(login.statusCode()).isEqualTo(204);
        var cookie = login.headers().allValues("Set-Cookie").stream().filter(value -> value.startsWith(COOKIE + "=")).reduce((first, last) -> last).orElseThrow(); // the last one wins in a browser
        return cookie.substring(COOKIE.length() + 1, cookie.indexOf(';'));
    }

    /** A plain request carrying only the long-lived cookie, as a browser without a session would send it. */
    private HttpResponse<String> withToken(HttpClient ignored, String path, String token) throws Exception {
        return HttpClient.newHttpClient().send(request(path).header("Cookie", COOKIE + "=" + token).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
