package io.printory.auth;

import io.printory.HttpIntegrationTest;
import java.net.CookieManager;
import java.net.http.HttpClient;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static org.assertj.core.api.Assertions.assertThat;

class LoginTest extends HttpIntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String LOGOUT = "/api/v1/auth/logout";
    private static final String WRONG_CREDENTIALS = "username=Owner&password=incorrect";

    @Autowired
    private DSLContext database;

    @Test
    void rotatesAndInvalidatesSessionsAndLimitsRepeatedLogins() throws Exception {
        try (var browser = browser(); var anonymous = HttpClient.newHttpClient()) {
            assertProblem(get(browser, ME), 401, "authentication_required");
            var token = csrf(browser);
            assertThat(send(browser, post(SETUP, token, CREDENTIALS)).statusCode())
                    .isEqualTo(201);

            var anonymousSession = sessionId(browser);
            assertProblem(send(browser, post(LOGIN, null, CREDENTIALS)), 403, "csrf_validation_failed");
            assertProblem(send(browser, post(LOGIN, token, CREDENTIALS.replace("username=Owner", "username=!"))),
                    401, "invalid_credentials");
            assertProblem(send(browser, post(LOGIN, token, "username=Owner&password=")), 401, "invalid_credentials");
            assertProblem(send(browser, post(LOGIN, token, "username=Owner&password=" + "a".repeat(73))),
                    401, "invalid_credentials");
            assertProblem(send(browser, post(LOGIN, token, CREDENTIALS.replace("username=Owner", "username=Unknown"))),
                    401, "invalid_credentials");
            assertProblem(send(browser, post(LOGIN, token, WRONG_CREDENTIALS)), 401, "invalid_credentials");
            assertThat(send(browser, post(LOGIN, token, CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(get(browser, ME).body()).contains("\"username\":\"owner\"");
            assertProblem(get(browser, "/actuator/env"), 403, "operation_forbidden");
            assertThat(sessionId(browser)).isNotEqualTo(anonymousSession);
            assertProblem(send(anonymous, request(ME).header("Cookie", "JSESSIONID=" + anonymousSession).build()),
                    401, "authentication_required");

            assertProblem(get(browser, LOGOUT), 404, "not_found");
            assertThat(get(browser, ME).statusCode()).isEqualTo(200);
            assertProblem(send(browser, post(LOGOUT, token, "")), 403, "csrf_validation_failed");
            var signedInSession = sessionId(browser);
            assertThat(send(browser, post(LOGOUT, csrf(browser), "")).statusCode()).isEqualTo(204);
            assertProblem(get(browser, ME), 401, "authentication_required");
            assertProblem(send(anonymous, request(ME).header("Cookie", "JSESSIONID=" + signedInSession).build()),
                    401, "authentication_required");

            var nextToken = csrf(browser);
            database.update(ACCOUNTS).set(ACCOUNTS.ENABLED, 0).where(ACCOUNTS.USERNAME.eq("owner")).execute();
            assertProblem(send(browser, post(LOGIN, nextToken, CREDENTIALS)), 401, "invalid_credentials");
            database.update(ACCOUNTS).set(ACCOUNTS.ENABLED, 1).where(ACCOUNTS.USERNAME.eq("owner")).execute();

            database.execute("ALTER TABLE accounts RENAME TO unavailable_accounts");
            try {
                assertProblem(send(browser, post(LOGIN, nextToken, CREDENTIALS)), 500, "internal_error");
                assertProblem(get(browser, ME), 401, "authentication_required");
            } finally {
                database.execute("ALTER TABLE unavailable_accounts RENAME TO accounts");
            }

            for (int attempt = 0; attempt < 7; attempt++) {
                assertProblem(send(browser, post(LOGIN, nextToken, WRONG_CREDENTIALS)), 401, "invalid_credentials");
            }
            var limited = send(browser, post(LOGIN, nextToken, CREDENTIALS));
            assertProblem(limited, 429, "too_many_requests");
            assertThat(limited.headers().firstValue("Retry-After")).contains("60");
        }
    }

    private static String sessionId(HttpClient browser) {
        var cookies = (CookieManager) browser.cookieHandler().orElseThrow();
        return cookies.getCookieStore().getCookies().getFirst().getValue();
    }
}
