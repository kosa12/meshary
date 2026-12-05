package io.printory.auth;

import io.printory.HttpIntegrationTest;
import java.net.http.HttpResponse;
import java.util.List;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static org.assertj.core.api.Assertions.assertThat;

class AdministratorLockoutTest extends HttpIntegrationTest {

    private static final String ACCOUNTS_API = "/api/v1/admin/accounts";
    private static final String LOGIN = "/api/v1/auth/login";

    @Autowired
    private DSLContext database;

    @Test
    void simultaneousDisableRequestsLeaveAnEnabledAdministrator() throws Exception {
        try (var first = browser(); var second = browser()) {
            assertThat(send(first, post(SETUP, csrf(first), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(first, post(LOGIN, csrf(first), CREDENTIALS)).statusCode()).isEqualTo(204);
            var firstToken = csrf(first);
            var backup = "username=Backup&password=" + PASSWORD;
            assertThat(send(first, post(ACCOUNTS_API, firstToken, backup + "&role=ADMIN")).statusCode()).isEqualTo(201);
            assertThat(send(second, post(LOGIN, csrf(second), backup)).statusCode()).isEqualTo(204);
            var secondToken = csrf(second);

            var json = new JsonMapper();
            var firstId = json.readTree(get(first, ME).body()).path("id").asString();
            var secondId = json.readTree(get(second, ME).body()).path("id").asString();
            var one = first.sendAsync(post(ACCOUNTS_API + "/" + secondId + "/enabled", firstToken, "enabled=false"),
                    HttpResponse.BodyHandlers.ofString());
            var two = second.sendAsync(post(ACCOUNTS_API + "/" + firstId + "/enabled", secondToken, "enabled=false"),
                    HttpResponse.BodyHandlers.ofString());
            var statuses = List.of(one.get().statusCode(), two.get().statusCode());
            assertThat(statuses.stream().filter(status -> status == 204).count()).isEqualTo(1);
            assertThat(statuses).allMatch(status -> status == 204 || status == 409 || status == 401);
            assertThat(database.fetchCount(ACCOUNTS.where(ACCOUNTS.ENABLED.eq(1).and(ACCOUNTS.ROLE.eq("ADMIN")))))
                    .isEqualTo(1);
            assertThat(List.of(get(first, ME).statusCode(), get(second, ME).statusCode()))
                    .containsExactlyInAnyOrder(200, 401);
        }
    }
}
