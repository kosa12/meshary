package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Behind a proxy on a private address, each forwarded client address has its own sign-in quota. */
class TrustedProxyTest extends HttpIntegrationTest {

    @DynamicPropertySource
    static void proxy(DynamicPropertyRegistry registry) {
        registry.add("server.forward-headers-strategy", () -> "native");
    }

    @Test
    void countsAttemptsPerForwardedClientAddress() throws Exception {
        try (var client = browser()) {
            assertThat(send(client, post(SETUP, csrf(client), CREDENTIALS)).statusCode()).isEqualTo(201);
            for (int index = 0; index < 30; index++) {
                assertProblem(attempt(client, "guess" + index, "203.0.113.9"), 401, "invalid_credentials");
            }
            assertProblem(attempt(client, "guess30", "203.0.113.9"), 429, "too_many_requests");
            assertProblem(attempt(client, "guess31", "203.0.113.10"), 401, "invalid_credentials");
        }
    }

    private HttpResponse<String> attempt(HttpClient client, String username, String forwardedFor) throws Exception {
        return SignInProtectionTest.attempt(client, username, "wrong-password-value", forwardedFor,
                request("/api/v1/auth/login"), csrf(client));
    }
}
