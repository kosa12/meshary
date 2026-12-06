package io.meshary.service;

import io.meshary.exception.BackupNotFoundException;
import io.meshary.exception.BackupRunningException;
import io.meshary.exception.RestoreNotConfirmedException;
import io.meshary.exception.RestoreRunningException;
import io.meshary.model.BackupStatus;
import io.meshary.model.BackupStatus.LastRestore;
import io.meshary.model.BackupStatus.Restore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Restores a backup in two parts. Here the backup is verified completely (manifest, database integrity, schema version,
 * every stored file's size and SHA-256) and, only if it is sound, a restore request is written and Meshary stops. The swap
 * itself is {@link PendingRestore}, at the next start. A backup that fails verification changes nothing.
 */
@Slf4j
@Service
public class Restores {

    private static final Pattern NAME = Pattern.compile("meshary-backup-\\d{8}-\\d{6}");
    private static final JsonMapper JSON = new JsonMapper();

    private final Backups backups;
    private final AppShutdown shutdown;
    private final Path dataDirectory;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "meshary-restore-check");
        thread.setDaemon(true);
        return thread;
    });
    private volatile @Nullable Restore state;

    public Restores(Backups backups, AppShutdown shutdown, @Value("${meshary.data-dir}") String dataDirectory) throws IOException {
        this.backups = backups;
        this.shutdown = shutdown;
        this.dataDirectory = Path.of(dataDirectory).toRealPath();
    }

    /** The backup status with the restore in progress, if any, and how the last restore ended. */
    public BackupStatus decorate(BackupStatus status) {
        return status.withRestore(state, lastRestore());
    }

    public void start(UUID actor, String name, @Nullable String confirm) {
        if (!"RESTORE".equals(confirm)) {
            throw new RestoreNotConfirmedException();
        }
        if (!NAME.matcher(name).matches()) {
            throw new BackupNotFoundException();
        }
        var current = state;
        if (current != null && ("VERIFYING".equals(current.phase()) || "RESTARTING".equals(current.phase()))) {
            throw new RestoreRunningException();
        }
        var folder = backups.root().resolve(name);
        if (!Files.isRegularFile(folder.resolve("manifest.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new BackupNotFoundException();
        }
        if (!backups.acquire()) {
            throw new BackupRunningException();
        }
        state = new Restore("VERIFYING", name, "Checking the backup…", 0, 0);
        log.warn("Restore of a backup requested by administrator: backup={} actor={}", name, actor);
        worker.execute(() -> check(folder, name));
    }

    private void check(Path folder, String name) {
        var restarting = false;
        try {
            var note = verify(folder, name);
            request(folder, note);
            state = new Restore("RESTARTING", name, "The backup is sound. Meshary is restarting to restore it…", 0, 0);
            restarting = true;
            shutdown.stop();
        } catch (IOException | RuntimeException failure) {
            var message = failure instanceof Rejected ? failure.getMessage() : "The backup could not be read.";
            log.warn("Restore refused: backup={} reason={}", name, failure instanceof Rejected ? message : failure.getClass().getName());
            state = new Restore("FAILED", name, message + " Nothing was changed.", 0, 0);
        } finally {
            if (!restarting) {
                backups.release();
            }
        }
    }

    private static final class Rejected extends RuntimeException {
        Rejected(String message) {
            super(message);
        }
    }

    /** Returns a note for the administrator, or throws {@link Rejected} when the backup cannot be restored. */
    private String verify(Path folder, String name) throws IOException {
        var manifest = JSON.readTree(Files.readString(folder.resolve("manifest.json")));
        if (manifest.path("format").asInt() != 1) {
            throw new Rejected("This backup has an unknown format.");
        }
        var current = backups.schemaVersion();
        try {
            if (Integer.parseInt(manifest.path("schemaVersion").asString()) > Integer.parseInt(current)) {
                throw new Rejected("This backup was made by a newer Meshary (database version "
                        + manifest.path("schemaVersion").asString() + "). Update Meshary first.");
            }
        } catch (NumberFormatException unknown) {
            throw new Rejected("This backup does not say which database version it has.");
        }
        var snapshot = folder.resolve("database").resolve("meshary.db");
        if (!Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS)) {
            throw new Rejected("The backup has no database.");
        }
        requireIntact(snapshot);

        var blobs = Backups.referenced(snapshot).stream().filter(blob -> "READY".equals(blob.state())).toList();
        var damaged = 0;
        var done = 0;
        for (var blob : blobs) {
            state = new Restore("VERIFYING", name, "Checking the files…", done++, blobs.size());
            var stored = folder.resolve("files").resolve(blob.owner()).resolve(blob.hash());
            if (!Files.isRegularFile(stored, LinkOption.NOFOLLOW_LINKS) || Files.size(stored) != blob.size()
                    || !blob.hash().equals(sha256(stored))) {
                damaged++;
            }
        }
        // Files a backup had to leave out are listed in its manifest; more missing than that means it was damaged since.
        var allowed = manifest.path("problemFiles").asInt();
        if (damaged > allowed) {
            throw new Rejected((damaged - allowed) + " files in this backup are missing or damaged.");
        }
        return damaged == 0 ? "" : damaged + " files were already missing when this backup was made.";
    }

    private static void requireIntact(Path snapshot) throws IOException {
        var source = new org.sqlite.SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + snapshot.toUri().toASCIIString());
        source.setReadOnly(true);
        try (var connection = source.getConnection(); var statement = connection.createStatement();
                var rows = statement.executeQuery("PRAGMA integrity_check")) {
            if (!rows.next() || !"ok".equals(rows.getString(1))) {
                throw new Rejected("The backup's database is damaged.");
            }
        } catch (java.sql.SQLException failure) {
            throw new Rejected("The backup's database cannot be opened.");
        }
    }

    private static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        try (var input = new DigestInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), digest)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private void request(Path folder, String note) throws IOException {
        var properties = new Properties();
        properties.setProperty("backup", folder.toString());
        properties.setProperty("note", note);
        properties.setProperty("requested", Instant.now().toString());
        var part = dataDirectory.resolve(PendingRestore.MARKER + ".part");
        try (var out = Files.newOutputStream(part)) {
            properties.store(out, null);
        }
        Files.move(part, dataDirectory.resolve(PendingRestore.MARKER), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
    }

    private @Nullable LastRestore lastRestore() {
        var file = dataDirectory.resolve(PendingRestore.RESULT);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (var in = Files.newInputStream(file)) {
            var properties = new Properties();
            properties.load(in);
            return new LastRestore(properties.getProperty("backup", ""), properties.getProperty("at", ""),
                    Boolean.parseBoolean(properties.getProperty("succeeded")), properties.getProperty("message", ""));
        } catch (IOException unreadable) {
            return null;
        }
    }
}
