package io.meshary.service;

import io.meshary.HttpIntegrationTest;
import io.meshary.model.UploadPath;
import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

// The tests share one database, and the first checks the state of a fresh installation.
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BackupScheduleTest extends HttpIntegrationTest {

    private static final String BACKUPS = "/api/v1/admin/backups";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private BackupSchedule schedule;

    @Autowired
    private DraftFiles draftFiles;

    @Test
    @Order(1)
    void theScheduleIsOffUntilEnabledAndRefusesBadOrTooFrequentExpressions() throws Exception {
        var folder = Files.createTempDirectory("meshary-schedule").toRealPath();
        try (var admin = browser(); var member = browser()) {
            signInAdmin(admin);
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin),
                    "username=plain&password=" + PASSWORD + "&role=USER")).statusCode()).isEqualTo(201);
            assertThat(send(member, post(LOGIN, csrf(member), "username=plain&password=" + PASSWORD)).statusCode()).isEqualTo(204);
            assertProblem(send(member, put(BACKUPS + "/schedule", csrf(member), "enabled=true&cron=0+3+*+*+*")), 403,
                    "operation_forbidden");

            var off = read(get(admin, BACKUPS), 200).path("schedule");
            assertThat(off.path("enabled").asBoolean()).isFalse();
            assertThat(off.path("nextRun").isNull()).isTrue();
            assertThat(off.path("timeZone").asString()).isEqualTo(ZoneId.systemDefault().getId());

            assertProblem(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=true&cron=0+3+*+*+*")), 409,
                    "backup_directory_not_set");
            setFolder(admin, folder.toString());
            assertProblem(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=true&cron=")), 400, "invalid_backup_schedule");
            for (var bad : new String[] {"nonsense", "61+3+*+*+*", "*+*+*+*+*", "*/5+*+*+*+*", "0+0+0+0"}) {
                assertProblem(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=true&cron=" + bad)), 400,
                        "invalid_backup_schedule");
            }
            for (var badKeep : new String[] {"0", "-1", "x", "1001"}) {
                assertProblem(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=true&cron=0+3+*+*+*&keep=" + badKeep)),
                        400, "invalid_backup_schedule");
            }
            assertThat(read(get(admin, BACKUPS), 200).path("schedule").path("enabled").asBoolean()).isFalse();

            for (var good : new String[] {"0+3+*+*+*", "30+2+*+*+MON", "@daily", "0+0+3+*+*+*"}) {
                var on = read(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=true&keep=3&cron=" + good)), 200)
                        .path("schedule");
                assertThat(on.path("enabled").asBoolean()).isTrue();
                assertThat(on.path("keep").asInt()).isEqualTo(3);
                assertThat(Instant.parse(on.path("nextRun").asString())).isAfter(Instant.now());
            }
            var stored = read(get(admin, BACKUPS), 200).path("schedule");
            assertThat(stored.path("cron").asString()).isEqualTo("0 0 3 * * *");

            var disabled = read(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=false&cron=0+3+*+*+*")), 200)
                    .path("schedule");
            assertThat(disabled.path("enabled").asBoolean()).isFalse();
            assertThat(disabled.path("cron").asString()).isEqualTo("0 3 * * *");
            assertThat(disabled.path("keep").isNull()).isTrue();
            assertThat(disabled.path("nextRun").isNull()).isTrue();
        }
    }

    @Test
    @Order(2)
    void aDueScheduleRunsABackupAndKeepingTheNewestOnlyRemovesOlderCompleteBackups() throws Exception {
        var folder = Files.createTempDirectory("meshary-schedule").toRealPath();
        try (var admin = browser()) {
            signInAdmin(admin);
            setFolder(admin, folder.toString());
            var ownerId = UUID.fromString(JSON.readTree(get(admin, ME).body()).path("id").asString());
            var model = read(send(admin, post("/api/v1/models", csrf(admin), "title=Kept")), 201);
            var stored = draftFiles.attach(ownerId, UUID.fromString(model.path("id").asString()),
                    UUID.fromString(model.path("draftId").asString()), UUID.randomUUID(), UploadPath.parse("part.stl"),
                    new ByteArrayInputStream("part".getBytes(UTF_8)));
            read(send(admin, put(BACKUPS + "/schedule", csrf(admin), "enabled=true&cron=0+3+*+*+*&keep=2")), 200);

            // The first look only records when the next run is due; nothing runs before that time.
            var now = ZonedDateTime.now();
            schedule.tick(now);
            schedule.tick(now.plusMinutes(1));
            Thread.sleep(300);
            assertThat(read(get(admin, BACKUPS), 200).path("backups").size()).isZero();

            var due = ZonedDateTime.ofInstant(Instant.parse(read(get(admin, BACKUPS), 200).path("schedule").path("nextRun")
                    .asString()), ZoneId.systemDefault());
            schedule.tick(due.plusMinutes(1));
            var first = awaitBackups(admin, 1);
            assertThat(first.path("last").path("message").asString()).startsWith("Scheduled backup complete");
            // A second tick right away is not due again.
            schedule.tick(due.plusMinutes(2));

            Thread.sleep(1100);
            backUp(admin);
            Thread.sleep(1100);
            var pruned = backUp(admin);
            assertThat(pruned.path("backups").size()).isEqualTo(2);
            assertThat(pruned.path("last").path("message").asString()).contains("Removed 1 older backups");
            var names = pruned.path("backups");
            var root = folder.resolve("meshary");
            assertThat(root.resolve(first.path("backups").get(0).path("name").asString())).doesNotExist();
            for (var backup : names) {
                assertThat(Files.readString(root.resolve(backup.path("name").asString()).resolve("files")
                        .resolve(ownerId.toString()).resolve(stored.sha256()))).isEqualTo("part");
            }

            // A backup that had to leave a file out never removes the good ones.
            Files.delete(dataDir.resolve("models").resolve(ownerId.toString()).resolve(stored.sha256()));
            Thread.sleep(1100);
            var damaged = backUp(admin);
            assertThat(damaged.path("backups").size()).isEqualTo(3);
            assertThat(damaged.path("last").path("message").asString()).contains("missing or damaged").doesNotContain("Removed");
        }
    }

    private void signInAdmin(HttpClient admin) throws Exception {
        if (read(get(admin, SETUP), 200).path("required").asBoolean()) {
            read(send(admin, post(SETUP, csrf(admin), CREDENTIALS)), 201);
        }
        assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
    }

    private void setFolder(HttpClient admin, String folder) throws Exception {
        read(send(admin, put(BACKUPS + "/directory", csrf(admin), "directory=" + URLEncoder.encode(folder, UTF_8))), 200);
    }

    private JsonNode backUp(HttpClient admin) throws Exception {
        var before = read(get(admin, BACKUPS), 200).path("last").path("finishedAt").asString();
        assertThat(send(admin, post(BACKUPS, csrf(admin), "")).statusCode()).isEqualTo(202);
        return await(admin, status -> !status.path("running").asBoolean()
                && !status.path("last").path("finishedAt").asString().equals(before));
    }

    private JsonNode awaitBackups(HttpClient admin, int count) throws Exception {
        return await(admin, status -> !status.path("running").asBoolean() && status.path("backups").size() == count);
    }

    private JsonNode await(HttpClient admin, java.util.function.Predicate<JsonNode> done) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            var status = read(get(admin, BACKUPS), 200);
            if (done.test(status)) {
                return status;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The backup did not finish");
    }

    private HttpRequest put(String path, String token, String fields) {
        return request(path).header("Content-Type", "application/x-www-form-urlencoded").header("X-CSRF-TOKEN", token)
                .PUT(HttpRequest.BodyPublishers.ofString(fields)).build();
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
