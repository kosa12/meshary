package io.meshary.auth;

import io.meshary.HttpIntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseHeadersTest extends HttpIntegrationTest {

    @DynamicPropertySource
    static void secureCookies(DynamicPropertyRegistry registry) {
        registry.add("server.servlet.session.cookie.secure", () -> "true");
    }

    @Test
    void sendsBrowserHardeningHeadersAndSecureSessionCookies() throws Exception {
        try (var client = browser()) {
            for (var path : new String[] {"/", "/api/v1/setup", "/api/v1/me"}) {
                var headers = get(client, path).headers();
                assertThat(headers.firstValue("Content-Security-Policy").orElseThrow())
                        .contains("default-src 'self'", "object-src 'none'", "frame-ancestors 'none'")
                        .doesNotContain(" 'unsafe-eval'", "http:", "*");
                assertThat(headers.firstValue("X-Content-Type-Options")).contains("nosniff");
                assertThat(headers.firstValue("X-Frame-Options")).contains("DENY");
                assertThat(headers.firstValue("Referrer-Policy")).contains("no-referrer");
                assertThat(headers.firstValue("Permissions-Policy").orElseThrow()).contains("camera=()");
            }
            // Only the STEP converter's worker may evaluate strings (occt-import-js builds functions with new Function).
            assertThat(get(client, "/assets/mesh.worker-abc123.js").headers().firstValue("Content-Security-Policy")
                    .orElseThrow()).contains("'unsafe-eval'", "'wasm-unsafe-eval'", "frame-ancestors 'none'");
            // The browser asks for the icons before anyone has signed in.
            for (var icon : new String[] {"/favicon.svg", "/favicon-32.png", "/apple-touch-icon.png", "/theme.js"}) {
                assertThat(get(client, icon).statusCode()).as(icon).isEqualTo(200);
            }
            // The session starts with the CSRF token request; a Secure cookie is never sent back over plain HTTP,
            // which is why the flag is opt-in.
            assertThat(get(client, "/api/v1/auth/csrf").headers().allValues("Set-Cookie")).anySatisfy(cookie ->
                    assertThat(cookie).startsWith("JSESSIONID=").contains("Secure", "HttpOnly", "SameSite=Lax"));
        }
    }
}
