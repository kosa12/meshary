package io.meshary.admin;

import io.meshary.service.PendingRestore;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

@Import(BackupFixture.Recording.class)
class RestoreRefusalTest extends BackupFixture {

    @Autowired
    private RecordingShutdown shutdown;

    @Test
    void aBackupThatFailsVerificationChangesNothingAndNeverStopsMeshary() throws Exception {
        try (var admin = browser()) {
            signInAdmin(admin);
            var root = setFolder(admin);
            var library = addModel(admin, "Damaged", "original bytes");
            var name = backUp(admin).path("backups").get(0).path("name").asString();
            var backup = root.resolve(name);
            var stored = backup.resolve("files").resolve(library.owner().toString()).resolve(library.hash());

            // A stored file that no longer matches its hash.
            Files.writeString(stored, "tampered bytes", UTF_8);
            assertThat(restore(admin, name, "missing or damaged")).contains("Nothing was changed");

            // A stored file that is gone.
            Files.delete(stored);
            assertThat(restore(admin, name, "missing or damaged")).contains("Nothing was changed");

            // A backup from a newer Meshary.
            var manifest = backup.resolve("manifest.json");
            var original = Files.readString(manifest);
            Files.writeString(manifest, original.replaceAll("\"schemaVersion\":\"?\\d+\"?", "\"schemaVersion\":\"999\""));
            assertThat(restore(admin, name, "newer Meshary")).contains("Nothing was changed");
            Files.writeString(manifest, original);

            // A damaged database.
            Files.write(backup.resolve("database").resolve("meshary.db"), new byte[] {1, 2, 3, 4});
            assertThat(restore(admin, name, "database")).contains("Nothing was changed");

            assertThat(dataDir.resolve(PendingRestore.MARKER)).doesNotExist();
            assertThat(shutdown.stops).hasValue(0);
            // The failed checks released their hold, so a normal backup still works.
            assertThat(backUp(admin).path("last").path("succeeded").asBoolean()).isTrue();
        }
    }

    /** Asks for a restore and returns the refusal message once it mentions the expected reason. */
    private String restore(java.net.http.HttpClient admin, String name, String reason) throws Exception {
        assertThat(send(admin, post(BACKUPS + "/" + name + "/restore", csrf(admin), "confirm=RESTORE")).statusCode()).isEqualTo(202);
        return await(admin, status -> "FAILED".equals(status.path("restore").path("phase").asString())
                && status.path("restore").path("message").asString().contains(reason) && !status.path("running").asBoolean())
                .path("restore").path("message").asString();
    }
}
