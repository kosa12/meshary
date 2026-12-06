package io.meshary.admin;

import io.meshary.service.PendingRestore;
import java.nio.file.Files;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

@Import(BackupFixture.Recording.class)
class RestoreTest extends BackupFixture {

    @Autowired
    private RecordingShutdown shutdown;

    @Test
    void aSoundBackupIsVerifiedThenARestoreIsRequestedAndMesharyStops() throws Exception {
        try (var admin = browser(); var member = browser()) {
            signInAdmin(admin);
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin),
                    "username=plain&password=" + PASSWORD + "&role=USER")).statusCode()).isEqualTo(201);
            assertThat(send(member, post(LOGIN, csrf(member), "username=plain&password=" + PASSWORD)).statusCode()).isEqualTo(204);
            var name = "meshary-backup-20990101-000000";
            assertProblem(send(member, post(BACKUPS + "/" + name + "/restore", csrf(member), "confirm=RESTORE")), 403,
                    "operation_forbidden");
            assertProblem(send(admin, post(BACKUPS + "/" + name + "/restore", csrf(admin), "confirm=RESTORE")), 409,
                    "backup_directory_not_set");

            var root = setFolder(admin);
            addModel(admin, "Restorable", "restorable bytes");
            var made = backUp(admin).path("backups").get(0).path("name").asString();

            assertProblem(send(admin, post(BACKUPS + "/" + made + "/restore", csrf(admin), "")), 400, "restore_not_confirmed");
            assertProblem(send(admin, post(BACKUPS + "/" + made + "/restore", csrf(admin), "confirm=restore")), 400,
                    "restore_not_confirmed");
            for (var bad : new String[] {"not-a-backup", "meshary-backup-20990101-000000", "meshary-backup-1-2"}) {
                assertProblem(send(admin, post(BACKUPS + "/" + bad + "/restore", csrf(admin), "confirm=RESTORE")), 404,
                        "backup_not_found");
            }
            assertThat(dataDir.resolve(PendingRestore.MARKER)).doesNotExist();
            assertThat(shutdown.stops).hasValue(0);

            assertThat(send(admin, post(BACKUPS + "/" + made + "/restore", csrf(admin), "confirm=RESTORE")).statusCode())
                    .isEqualTo(202);
            var status = await(admin, s -> "RESTARTING".equals(s.path("restore").path("phase").asString()));
            assertThat(status.path("restore").path("backup").asString()).isEqualTo(made);
            assertThat(shutdown.stops).hasValue(1);

            var request = new Properties();
            try (var in = Files.newInputStream(dataDir.resolve(PendingRestore.MARKER))) {
                request.load(in);
            }
            assertThat(request.getProperty("backup")).isEqualTo(root.resolve(made).toString());

            // While Meshary is about to stop, nothing else may start.
            assertProblem(send(admin, post(BACKUPS + "/" + made + "/restore", csrf(admin), "confirm=RESTORE")), 409,
                    "restore_running");
            assertProblem(send(admin, post(BACKUPS, csrf(admin), "")), 409, "backup_running");
        }
    }
}
