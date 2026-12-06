package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

/** Without a configured proxy, forwarded-address headers are untrusted and every attempt counts against the real address. */
@ExtendWith(OutputCaptureExtension.class)
class SignInProtectionTest extends HttpIntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";

    @Test
    void logsFailedSignInsAndLimitsOneAddressEvenWhenItClaimsOtherAddresses(CapturedOutput output) throws Exception {
        try (var client = browser()) {
            assertThat(send(client, post(SETUP, csrf(client), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertProblem(attempt(client, "Owner", "wrong-password-value", "198.51.100.1"), 401, "invalid_credentials");
            assertThat(output.getOut()).contains("Sign-in failed: username=owner address=")
                    .doesNotContain("wrong-password-value").doesNotContain("198.51.100.1");

            for (int index = 1; index < 30; index++) {
                assertProblem(attempt(client, "guess" + index, "wrong-password-value", "198.51.100." + (index + 1)),
                        401, "invalid_credentials");
            }
            assertProblem(attempt(client, "guess30", "wrong-password-value", "198.51.100.200"), 429, "too_many_requests");
            assertThat(output.getOut()).contains("Sign-in throttled: username=guess30 address=");
        }
    }

    static HttpResponse<String> attempt(HttpClient client, String username, String password, String forwardedFor,
            HttpRequest.Builder request, String token) throws Exception {
        return send(client, request.header("X-CSRF-TOKEN", token).header("X-Forwarded-For", forwardedFor)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("username=" + username + "&password=" + password)).build());
    }

    private HttpResponse<String> attempt(HttpClient client, String username, String password, String forwardedFor)
            throws Exception {
        return attempt(client, username, password, forwardedFor, request(LOGIN), csrf(client));
    }
}
