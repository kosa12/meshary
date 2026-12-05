package io.printory.auth;

import io.printory.HttpIntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AccountPasswordTest extends HttpIntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String CHANGE = "/api/v1/me/password";

    @Test
    void concurrentChangesAcceptOnlyOneCurrentPasswordAndRevokeBothSessions() throws Exception {
        try (var first = browser(); var second = browser()) {
            assertThat(send(first, post(SETUP, csrf(first), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(first, post(LOGIN, csrf(first), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(send(second, post(LOGIN, csrf(second), CREDENTIALS)).statusCode()).isEqualTo(204);
            var firstToken = csrf(first);
            var secondToken = csrf(second);
            var firstPassword = "fixture-first-new-password";
            var secondPassword = "fixture-second-new-password";
            assertProblem(send(first, post(CHANGE, firstToken, "currentPassword=incorrect&newPassword=" + firstPassword)),
                    401, "invalid_credentials");
            assertProblem(send(first, post(CHANGE, firstToken, "currentPassword=" + PASSWORD + "&newPassword=short")),
                    400, "invalid_new_password");
            assertThat(get(first, ME).statusCode()).isEqualTo(200);

            var one = first.sendAsync(post(CHANGE, firstToken, "currentPassword=" + PASSWORD + "&newPassword=" + firstPassword),
                    HttpResponse.BodyHandlers.ofString());
            var two = second.sendAsync(post(CHANGE, secondToken, "currentPassword=" + PASSWORD + "&newPassword=" + secondPassword),
                    HttpResponse.BodyHandlers.ofString());
            int firstStatus = one.get().statusCode();
            assertThat(List.of(firstStatus, two.get().statusCode())).containsExactlyInAnyOrder(204, 401);
            assertProblem(get(first, ME), 401, "authentication_required");
            assertProblem(get(second, ME), 401, "authentication_required");
            assertProblem(send(first, post(LOGIN, csrf(first), CREDENTIALS)), 401, "invalid_credentials");
            var winner = firstStatus == 204 ? firstPassword : secondPassword;
            assertThat(send(first, post(LOGIN, csrf(first), "username=Owner&password=" + winner)).statusCode()).isEqualTo(204);
        }
    }
}
