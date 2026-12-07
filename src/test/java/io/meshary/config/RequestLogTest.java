package io.meshary.config;

import io.meshary.HttpIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class RequestLogTest extends HttpIntegrationTest {

    @Test
    void logsRequestsAndSignInsWithARequestIdAndWithoutSecretsOrSearchTerms(CapturedOutput output) throws Exception {
        try (var browser = browser()) {
            send(browser, post(SETUP, csrf(browser), CREDENTIALS));
            var signIn = send(browser, post("/api/v1/auth/login", csrf(browser), CREDENTIALS));
            var id = signIn.headers().firstValue("X-Request-Id").orElseThrow();
            var created = send(browser, post("/api/v1/models", csrf(browser), "title=Logged"));
            get(browser, "/api/v1/models?q=secretsearch");
            send(browser, post("/api/v1/auth/logout", csrf(browser), ""));

            assertThat(output.getOut())
                    .contains("[" + id + "]", "Signed in: account=", "Signed out: account=", "POST /api/v1/auth/login -> 204")
                    .containsPattern("POST /api/v1/models -> 201 in \\d+ ms account=[0-9a-f-]{36}")
                    .doesNotContain(PASSWORD, "secretsearch", "GET /api/v1/models");
            assertThat(created.headers().firstValue("X-Request-Id")).isPresent().get().isNotEqualTo(id);
        }
    }
}
