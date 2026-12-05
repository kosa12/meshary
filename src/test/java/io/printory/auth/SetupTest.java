package io.printory.auth;

import io.printory.HttpIntegrationTest;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static org.assertj.core.api.Assertions.assertThat;

class SetupTest extends HttpIntegrationTest {

    @Autowired
    private DSLContext database;

    @Test
    void createsExactlyOneAdministratorAndStoresOnlyThePasswordHash() throws Exception {
        try (var browser = browser(); var contender = browser()) {
            assertThat(get(browser, SETUP).body()).contains("\"required\":true");
            assertProblem(send(browser, post(SETUP, null, CREDENTIALS)), 403, "csrf_validation_failed");

            var token = csrf(browser);
            var contenderToken = csrf(contender);
            var alternativeCredentials = CREDENTIALS.replace("username=Owner", "username=Other");
            assertProblem(send(contender, post(SETUP, token, alternativeCredentials)), 403, "csrf_validation_failed");
            assertProblem(send(browser, post(SETUP, token, CREDENTIALS.replace("username=Owner", "username=!"))),
                    400, "invalid_account_details");
            assertProblem(send(browser, post(SETUP, token, "username=Owner&password=too-short")),
                    400, "invalid_account_details");
            assertProblem(send(browser, post(SETUP, token, "username=Owner")), 400, "invalid_request");
            var jsonSetup = request(SETUP).header("Content-Type", "application/json").header("X-CSRF-TOKEN", token)
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertProblem(send(browser, jsonSetup), 415, "unsupported_content_type");
            assertThat(database.fetchCount(ACCOUNTS)).isZero();

            var setup = post(SETUP, token, CREDENTIALS);
            database.execute("""
                    CREATE TRIGGER reject_setup_write BEFORE INSERT ON accounts
                    BEGIN SELECT RAISE(ABORT, 'fixture write failure'); END
                    """);
            try {
                assertProblem(send(browser, setup), 500, "internal_error");
                assertThat(database.fetchCount(ACCOUNTS)).isZero();
                assertThat(get(browser, SETUP).body()).contains("\"required\":true");
            } finally {
                database.execute("DROP TRIGGER reject_setup_write");
            }

            var first = browser.sendAsync(setup, HttpResponse.BodyHandlers.ofString());
            var second = contender.sendAsync(post(SETUP, contenderToken, alternativeCredentials), HttpResponse.BodyHandlers.ofString());
            var firstStatus = first.get().statusCode();
            assertThat(List.of(firstStatus, second.get().statusCode())).containsExactlyInAnyOrder(201, 409);
            assertProblem(send(browser, setup), 409, "setup_closed");
            assertThat(get(browser, SETUP).body()).contains("\"required\":false");

            var account = database.selectFrom(ACCOUNTS).fetchSingle();
            assertThat(account.getUsername()).isEqualTo(firstStatus == 201 ? "owner" : "other");
            assertThat(account.getRole()).isEqualTo("ADMIN");
            assertThat(new BCryptPasswordEncoder().matches(PASSWORD, account.getPasswordHash())).isTrue();
            assertThat(account.getPasswordHash()).isNotEqualTo(PASSWORD);
        }
    }
}
