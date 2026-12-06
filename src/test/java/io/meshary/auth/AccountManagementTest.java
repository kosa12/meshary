package io.meshary.auth;

import io.meshary.HttpIntegrationTest;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class AccountManagementTest extends HttpIntegrationTest {

    private static final String ACCOUNTS = "/api/v1/admin/accounts";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String USER_FIELDS = "username=Member&password=" + PASSWORD;
    private static final String RESET_PASSWORD = "fixture-reset-password";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private DSLContext database;

    @Test
    void controlsAccountsAndRevokesSessionsAcrossDisableEnableAndReset(CapturedOutput output) throws Exception {
        try (var admin = browser(); var member = browser(); var secondSession = browser()) {
            assertProblem(get(member, ACCOUNTS), 401, "authentication_required");
            assertThat(submit(admin, SETUP, CREDENTIALS).statusCode()).isEqualTo(201);
            assertThat(submit(admin, LOGIN, CREDENTIALS).statusCode()).isEqualTo(204);

            var adminToken = csrf(admin);
            var own = JSON.readTree(get(admin, ME).body());
            assertThat(own.path("role").asString()).isEqualTo("ADMIN");
            var adminPath = ACCOUNTS + "/" + own.path("id").asString();
            assertProblem(send(admin, post(adminPath + "/enabled", adminToken, "enabled=false")),
                    403, "self_disable_not_allowed");
            assertProblem(send(admin, post(adminPath + "/password", adminToken, "password=" + RESET_PASSWORD)),
                    403, "operation_forbidden");
            assertProblem(send(admin, post(ACCOUNTS + "/" + UUID.randomUUID() + "/enabled", adminToken, "enabled=false")),
                    404, "account_not_found");
            assertProblem(send(admin, post(ACCOUNTS, adminToken, "username=Member&password=short&role=USER")),
                    400, "invalid_new_password");

            var created = send(admin, post(ACCOUNTS, adminToken, USER_FIELDS + "&role=USER"));
            assertThat(created.statusCode()).isEqualTo(201);
            var account = JSON.readTree(created.body());
            var memberPath = ACCOUNTS + "/" + account.path("id").asString();
            assertThat(account.path("username").asString()).isEqualTo("member");
            assertThat(account.path("role").asString()).isEqualTo("USER");
            assertThat(account.path("enabled").asBoolean()).isTrue();
            var listing = get(admin, ACCOUNTS);
            assertThat(listing.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(listing.body()).size()).isEqualTo(2);
            assertThat(listing.body()).doesNotContain(PASSWORD, "passwordHash", "authGeneration");
            assertProblem(send(admin, post(ACCOUNTS, adminToken, USER_FIELDS.replace("Member", "mEMBER") + "&role=ADMIN")),
                    409, "username_taken");
            assertThat(send(admin, post(ACCOUNTS, adminToken, "username=Backup&password=" + PASSWORD + "&role=ADMIN"))
                    .statusCode()).isEqualTo(201);
            assertProblem(send(admin, post(adminPath + "/enabled", adminToken, "enabled=false")),
                    403, "self_disable_not_allowed");

            assertThat(submit(member, LOGIN, USER_FIELDS).statusCode()).isEqualTo(204);
            assertThat(submit(secondSession, LOGIN, USER_FIELDS).statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(get(member, ME).body()).path("id").asString()).isEqualTo(account.path("id").asString());
            assertProblem(get(member, ACCOUNTS), 403, "operation_forbidden");
            assertProblem(submit(member, ACCOUNTS, "username=Other&password=" + PASSWORD + "&role=ADMIN"),
                    403, "operation_forbidden");
            assertProblem(submit(member, memberPath + "/enabled", "enabled=false"), 403, "operation_forbidden");
            assertProblem(submit(member, adminPath + "/password", "password=" + RESET_PASSWORD),
                    403, "operation_forbidden");
            assertProblem(send(admin, post(memberPath + "/enabled", null, "enabled=false")),
                    403, "csrf_validation_failed");

            database.execute("ALTER TABLE accounts RENAME TO unavailable_accounts");
            try {
                assertProblem(get(member, ME), 500, "internal_error");
            } finally {
                database.execute("ALTER TABLE unavailable_accounts RENAME TO accounts");
            }
            assertThat(get(member, ME).statusCode()).isEqualTo(200);

            assertThat(send(admin, post(memberPath + "/enabled", adminToken, "enabled=false")).statusCode()).isEqualTo(204);
            assertProblem(get(member, ME), 401, "authentication_required");
            assertProblem(submit(member, LOGIN, USER_FIELDS), 401, "invalid_credentials");
            assertThat(send(admin, post(memberPath + "/enabled", adminToken, "enabled=true")).statusCode()).isEqualTo(204);
            assertProblem(get(secondSession, ME), 401, "authentication_required");
            assertThat(submit(member, LOGIN, USER_FIELDS).statusCode()).isEqualTo(204);
            assertThat(send(admin, post(memberPath + "/enabled", adminToken, "enabled=true")).statusCode()).isEqualTo(204);
            assertThat(get(member, ME).statusCode()).isEqualTo(200);

            assertThat(send(admin, post(memberPath + "/password", adminToken, "password=" + RESET_PASSWORD)).statusCode())
                    .isEqualTo(204);
            assertProblem(get(member, ME), 401, "authentication_required");
            assertProblem(submit(member, LOGIN, USER_FIELDS), 401, "invalid_credentials");
            assertThat(submit(member, LOGIN, "username=member&password=" + RESET_PASSWORD).statusCode()).isEqualTo(204);
            var renamePath = memberPath + "/username";
            assertProblem(submit(member, renamePath, "username=Sneaky"), 403, "operation_forbidden");
            assertProblem(submit(admin, renamePath, "username=Owner"), 409, "username_taken");
            assertProblem(submit(admin, renamePath, "username=not%20valid!"), 400, "invalid_account_details");
            assertProblem(submit(admin, ACCOUNTS + "/" + UUID.randomUUID() + "/username", "username=Ghost"),
                    404, "account_not_found");
            assertThat(submit(admin, renamePath, "username=Renamed").statusCode()).isEqualTo(204);
            assertThat(submit(admin, renamePath, "username=renamed").statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(get(member, ME).body()).path("username").asString()).isEqualTo("renamed");
            assertProblem(submit(secondSession, LOGIN, USER_FIELDS), 401, "invalid_credentials");
            assertThat(submit(secondSession, LOGIN, "username=renamed&password=" + RESET_PASSWORD).statusCode())
                    .isEqualTo(204);
            assertThat(submit(admin, adminPath + "/username", "username=Boss").statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(get(admin, ME).body()).path("username").asString()).isEqualTo("boss");
            assertThat(get(admin, ME).statusCode()).isEqualTo(200);

            var adminId = own.path("id").asString();
            var memberId = account.path("id").asString();
            var log = output.getOut();
            assertThat(log).contains("Account created: account=" + memberId + " role=USER")
                    .contains("Account disabled: account=" + memberId + " actor=" + adminId)
                    .contains("Account enabled: account=" + memberId + " actor=" + adminId)
                    .contains("Account password reset: account=" + memberId + " actor=" + adminId)
                    .contains("Account renamed: account=" + memberId + " actor=" + adminId)
                    .contains("Account renamed: account=" + adminId + " actor=" + adminId);
            // Secrets and user-chosen names stay out of the log, and a refused change is not logged as done.
            assertThat(log).doesNotContain(PASSWORD).doesNotContain(RESET_PASSWORD).doesNotContain("Sneaky")
                    .doesNotContain("Ghost").doesNotContain("Boss");
            assertThat(count(log, "Account renamed: account=" + memberId)).isEqualTo(2);
        }
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    private HttpResponse<String> submit(HttpClient client, String path, String fields) throws Exception {
        return send(client, post(path, csrf(client), fields));
    }
}
