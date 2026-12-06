package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static io.meshary.database.generated.Tables.ACCOUNTS;
import static org.assertj.core.api.Assertions.assertThat;

class PasswordHashUpgradeTest extends HttpIntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";

    @Autowired
    private DSLContext database;

    private String hash() {
        return database.select(ACCOUNTS.PASSWORD_HASH).from(ACCOUNTS).where(ACCOUNTS.USERNAME.eq("owner")).fetchOne(ACCOUNTS.PASSWORD_HASH);
    }

    private int generation() {
        return database.select(ACCOUNTS.AUTH_GENERATION).from(ACCOUNTS).where(ACCOUNTS.USERNAME.eq("owner")).fetchOne(ACCOUNTS.AUTH_GENERATION);
    }

    @Test
    void newHashesUseCost12AndOlderOnesAreUpgradedAtSignInWithoutEndingSessions() throws Exception {
        try (var browser = browser(); var second = browser()) {
            assertThat(send(browser, post(SETUP, csrf(browser), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(hash()).startsWith("$2a$12$");

            // An account created before the upgrade has a cost-10 hash.
            var old = new BCryptPasswordEncoder(10).encode(PASSWORD);
            database.update(ACCOUNTS).set(ACCOUNTS.PASSWORD_HASH, old).where(ACCOUNTS.USERNAME.eq("owner")).execute();
            var generation = generation();

            assertThat(send(browser, post(LOGIN, csrf(browser), "username=Owner&password=wrong-password-1")).statusCode()).isEqualTo(401);
            assertThat(hash()).isEqualTo(old);

            assertThat(send(browser, post(LOGIN, csrf(browser), CREDENTIALS)).statusCode()).isEqualTo(204);
            var upgraded = hash();
            assertThat(upgraded).startsWith("$2a$12$").isNotEqualTo(old);
            assertThat(new BCryptPasswordEncoder().matches(PASSWORD, upgraded)).isTrue();
            assertThat(generation()).isEqualTo(generation);
            assertThat(get(browser, ME).statusCode()).isEqualTo(200);

            // A hash that is already current is left alone, and the same password still works.
            assertThat(send(second, post(LOGIN, csrf(second), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(hash()).isEqualTo(upgraded);
            assertThat(get(browser, ME).statusCode()).isEqualTo(200);
        }
    }
}
