package io.meshary.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class PendingRestoreTest {

    private static final String OWNER = UUID.randomUUID().toString();
    private static final String KEPT = "a".repeat(64);
    private static final String ADDED = "b".repeat(64);

    @TempDir
    Path root;

    private Path data;
    private Path files;
    private Path backup;

    private void fixture() throws Exception {
        data = Files.createDirectories(root.resolve("data"));
        files = Files.createDirectories(root.resolve("files"));
        Files.createDirectories(data.resolve("database"));
        Files.writeString(data.resolve("database").resolve("meshary.db"), "old database");
        Files.writeString(data.resolve("database").resolve("meshary.db-wal"), "old log");
        Files.createDirectories(data.resolve("thumbnails"));
        Files.writeString(data.resolve("thumbnails").resolve("old.png"), "old thumbnail");
        Files.createDirectories(files.resolve(OWNER));
        Files.writeString(files.resolve(OWNER).resolve(KEPT), "kept in place");

        backup = Files.createDirectories(root.resolve("backups").resolve("meshary-backup-20261206-101500"));
        Files.writeString(backup.resolve("manifest.json"), "{}");
        Files.createDirectories(backup.resolve("database"));
        Files.writeString(backup.resolve("database").resolve("meshary.db"), "restored database");
        Files.createDirectories(backup.resolve("thumbnails"));
        Files.writeString(backup.resolve("thumbnails").resolve("new.png"), "new thumbnail");
        Files.createDirectories(backup.resolve("files").resolve(OWNER));
        Files.writeString(backup.resolve("files").resolve(OWNER).resolve(KEPT), "KEPT IN PLACE");
        Files.writeString(backup.resolve("files").resolve(OWNER).resolve(ADDED), "added by the restore");
        Files.writeString(backup.resolve("files").resolve(OWNER).resolve("not-a-hash"), "ignored");
    }

    private void request(Path folder) throws Exception {
        var properties = new Properties();
        properties.setProperty("backup", folder.toString());
        try (var out = Files.newOutputStream(data.resolve(PendingRestore.MARKER))) {
            properties.store(out, null);
        }
    }

    private Properties result() throws Exception {
        var properties = new Properties();
        try (var in = Files.newInputStream(data.resolve(PendingRestore.RESULT))) {
            properties.load(in);
        }
        return properties;
    }

    @Test
    void doesNothingWithoutARequest() throws Exception {
        fixture();
        PendingRestore.apply(data, "");
        assertThat(Files.readString(data.resolve("database").resolve("meshary.db"))).isEqualTo("old database");
        assertThat(data.resolve(PendingRestore.RESULT)).doesNotExist();
    }

    @Test
    void swapsTheDatabaseAndThumbnailsKeepsTheOldOnesAndOnlyAddsFiles() throws Exception {
        fixture();
        request(backup);
        PendingRestore.apply(data, files.toString());

        assertThat(Files.readString(data.resolve("database").resolve("meshary.db"))).isEqualTo("restored database");
        assertThat(data.resolve("database").resolve("meshary.db-wal")).doesNotExist();
        assertThat(data.resolve("thumbnails").resolve("new.png")).exists();
        assertThat(data.resolve("thumbnails").resolve("old.png")).doesNotExist();
        assertThat(Files.readString(files.resolve(OWNER).resolve(ADDED))).isEqualTo("added by the restore");
        assertThat(Files.readString(files.resolve(OWNER).resolve(KEPT))).isEqualTo("kept in place");
        assertThat(files.resolve(OWNER).resolve("not-a-hash")).doesNotExist();
        assertThat(data.resolve(PendingRestore.MARKER)).doesNotExist();
        assertThat(data.resolve("database.restoring")).doesNotExist();
        assertThat(data.resolve("thumbnails.restoring")).doesNotExist();

        try (Stream<Path> kept = Files.list(data.resolve(PendingRestore.PREVIOUS))) {
            var previous = kept.toList();
            assertThat(previous).hasSize(1);
            assertThat(Files.readString(previous.get(0).resolve("database").resolve("meshary.db"), UTF_8)).isEqualTo("old database");
            assertThat(Files.readString(previous.get(0).resolve("database").resolve("meshary.db-wal"), UTF_8)).isEqualTo("old log");
            assertThat(previous.get(0).resolve("thumbnails").resolve("old.png")).exists();
        }
        var result = result();
        assertThat(result.getProperty("succeeded")).isEqualTo("true");
        assertThat(result.getProperty("backup")).isEqualTo("meshary-backup-20261206-101500");
    }

    @Test
    void anIncompleteBackupChangesNothingAndTheFailureIsRecorded() throws Exception {
        fixture();
        Files.delete(backup.resolve("manifest.json"));
        request(backup);
        PendingRestore.apply(data, files.toString());

        assertThat(Files.readString(data.resolve("database").resolve("meshary.db"))).isEqualTo("old database");
        assertThat(data.resolve("thumbnails").resolve("old.png")).exists();
        assertThat(files.resolve(OWNER).resolve(ADDED)).doesNotExist();
        assertThat(data.resolve(PendingRestore.MARKER)).doesNotExist();
        assertThat(result().getProperty("succeeded")).isEqualTo("false");
        assertThat(result().getProperty("message")).contains("nothing was changed");
    }

    @Test
    void aMissingBackupFolderIsReportedAsAFailure() throws Exception {
        fixture();
        request(root.resolve("backups").resolve("gone"));
        PendingRestore.apply(data, "");
        assertThat(Files.readString(data.resolve("database").resolve("meshary.db"))).isEqualTo("old database");
        assertThat(result().getProperty("succeeded")).isEqualTo("false");
    }
}
