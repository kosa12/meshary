package io.printory.model;

import io.printory.HttpIntegrationTest;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.REVISIONS;
import static org.assertj.core.api.Assertions.assertThat;

class ModelDraftTransactionTest extends HttpIntegrationTest {

    @Autowired
    private DSLContext database;

    @Test
    void failedDraftCreationRollsBackItsModelAndCanBeRetried() throws Exception {
        try (var browser = browser()) {
            assertThat(send(browser, post(SETUP, csrf(browser), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(browser, post("/api/v1/auth/login", csrf(browser), CREDENTIALS)).statusCode()).isEqualTo(204);
            var create = post("/api/v1/models", csrf(browser), "title=Gear");
            database.execute("""
                    CREATE TRIGGER reject_fixture_draft BEFORE INSERT ON revisions
                    BEGIN SELECT RAISE(ABORT, 'fixture draft insert failure'); END
                    """);
            try {
                assertProblem(send(browser, create), 500, "internal_error");
                assertThat(database.fetchCount(MODELS)).isZero();
                assertThat(database.fetchCount(REVISIONS)).isZero();
            } finally {
                database.execute("DROP TRIGGER reject_fixture_draft");
            }
            assertThat(send(browser, create).statusCode()).isEqualTo(201);
            assertThat(database.fetchCount(MODELS)).isEqualTo(1);
            assertThat(database.fetchCount(REVISIONS.where(REVISIONS.STATE.eq("DRAFT")))).isEqualTo(1);
        }
    }
}
