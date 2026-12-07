package io.meshary.service;

import io.meshary.exception.BackupNotConfiguredException;
import io.meshary.exception.BackupRunningException;
import io.meshary.exception.InvalidBackupDirectoryException;
import io.meshary.model.BackupStatus;
import io.meshary.model.BackupStatus.BackupInfo;
import io.meshary.model.BackupStatus.Outcome;
import io.meshary.repository.SettingsRepository;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.extern.slf4j.Slf4j;
import org.jooq.DSLContext;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;
import org.sqlite.SQLiteDataSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Copies the whole library into a folder the administrator chose. Each backup is a folder holding a consistent SQLite
 * snapshot ({@code VACUUM INTO}, in {@code database/} as in the data directory), the stored files that snapshot refers to, the thumbnails and a manifest. It is built
 * under a {@code .partial} name and renamed when complete, so a folder without a manifest is never listed as a backup.
 */
@Slf4j
@Service
public class Backups {

    static final String SETTING = "backup.directory";
    static final String FOLDER = "meshary";
    private static final String PERMISSION_HINT = "Meshary runs as user 10001, so the folder must be writable by that user; "
            + "in Docker, mount a volume or folder there (for example meshary-backups:/backups) instead of using a path inside the image.";
    static final String PREFIX = "meshary-backup-";
    static final String KEEP = "backup.keep";
    private static final String PARTIAL = ".partial";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    private static final JsonMapper JSON = new JsonMapper();

    private final SettingsRepository settings;
    private final DSLContext database;
    private final BlobStore blobs;
    private final Path dataDirectory;
    private final ObjectProvider<BuildProperties> build;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "meshary-backup");
        thread.setDaemon(true);
        return thread;
    });
    private final String defaultDirectory;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile @Nullable Outcome last;

    public Backups(SettingsRepository settings, DSLContext database, BlobStore blobs, ObjectProvider<BuildProperties> build,
            @Value("${meshary.data-dir}") String dataDirectory, @Value("${meshary.backup-dir:}") String defaultDirectory) throws IOException {
        this.defaultDirectory = defaultDirectory.trim();
        this.settings = settings;
        this.database = database;
        this.blobs = blobs;
        this.build = build;
        this.dataDirectory = Path.of(dataDirectory).toRealPath();
    }

    /** The administrator's folder, or else the one the deployment offers (the Docker image sets /backups), created on first use. */
    private Optional<String> chosen() {
        var saved = settings.find(SETTING);
        if (saved.isPresent() || defaultDirectory.isBlank()) {
            return saved;
        }
        try {
            return Optional.of(validate(defaultDirectory, true).toString());
        } catch (InvalidBackupDirectoryException unusable) {
            return Optional.empty();
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
    }

    public BackupStatus status() {
        var chosen = chosen().orElse(null);
        if (chosen == null) {
            return new BackupStatus(null, null, running.get(), last, List.of(), null, null, null);
        }
        try {
            return new BackupStatus(chosen, null, running.get(), last, list(validate(chosen, false)), null, null, null);
        } catch (InvalidBackupDirectoryException problem) {
            return new BackupStatus(chosen, problem.getMessage(), running.get(), last, List.of(), null, null, null);
        }
    }

    /** A blank folder removes the setting. Existing backups stay where they are. The stored folder includes the {@value #FOLDER} part. */
    public BackupStatus setDirectory(UUID actor, @Nullable String directory) {
        if (directory == null || directory.isBlank()) {
            settings.delete(SETTING);
            log.info("Backup folder cleared by administrator: actor={}", actor);
        } else {
            var real = validate(directory, true);
            settings.put(SETTING, real.toString());
            log.info("Backup folder changed by administrator: actor={}", actor);
        }
        return status();
    }

    public void start(UUID actor) {
        var chosen = chosen().orElseThrow(BackupNotConfiguredException::new);
        var root = validate(chosen, false);
        if (!running.compareAndSet(false, true)) {
            throw new BackupRunningException();
        }
        log.info("Backup started by administrator: actor={}", actor);
        run(root, "Backup");
    }

    /** Starts the scheduled backup; returns false (and remembers why) when it cannot run now. */
    boolean startScheduled() {
        Path root;
        try {
            root = validate(chosen().orElseThrow(BackupNotConfiguredException::new), false);
        } catch (InvalidBackupDirectoryException | BackupNotConfiguredException problem) {
            last = new Outcome(Instant.now().toString(), false, "The scheduled backup could not start: " + problem.getMessage());
            log.warn("Scheduled backup could not start: {}", problem.getMessage());
            return false;
        }
        if (!running.compareAndSet(false, true)) {
            log.warn("Scheduled backup skipped: another backup is still running");
            return false;
        }
        log.info("Scheduled backup started");
        run(root, "Scheduled backup");
        return true;
    }

    private void run(Path root, String label) {
        worker.execute(() -> {
            try {
                var made = create(root);
                var message = made.problemFiles() == 0
                        ? label + " complete: " + made.files() + " files."
                        : label + " finished, but " + made.problemFiles() + " files were missing or damaged and are not in it.";
                // Old backups are only removed after a complete one, so a damaged run never costs you the good ones.
                var removed = made.problemFiles() == 0 ? prune(root, made.name()) : 0;
                last = new Outcome(Instant.now().toString(), true,
                        removed == 0 ? message : message + " Removed " + removed + " older backups.");
                log.info("Backup finished: name={} files={} problemFiles={} removed={}", made.name(), made.files(),
                        made.problemFiles(), removed);
            } catch (IOException | RuntimeException failure) {
                last = new Outcome(Instant.now().toString(), false, "The backup failed. Check the folder and free space.");
                log.error("Backup failed ({})", failure.getClass().getName(), failure);
            } finally {
                running.set(false);
            }
        });
    }

    /**
     * Backups always live in a folder named {@value #FOLDER}: the chosen path gets one appended unless it already ends in it.
     * The folder must be writable and separate from the library itself. {@code create} makes it when it is missing, which only
     * happens when an administrator saves the setting: a backup run never recreates a folder, so an unplugged disk is not
     * silently replaced by a folder on the wrong one.
     */
    Path validate(String chosen, boolean create) {
        Path path;
        try {
            path = Path.of(chosen.trim());
        } catch (InvalidPathException invalid) {
            throw new InvalidBackupDirectoryException("That is not a valid path.");
        }
        if (!path.isAbsolute()) {
            throw new InvalidBackupDirectoryException("Use an absolute path, such as /backups.");
        }
        path = path.normalize();
        if (path.getFileName() == null || !FOLDER.equals(path.getFileName().toString())) {
            path = path.resolve(FOLDER);
        }
        requireSeparateFromLibrary(path);
        Path real;
        try {
            if (create) {
                Files.createDirectories(path);
            }
            real = path.toRealPath();
        } catch (java.nio.file.AccessDeniedException denied) {
            throw new InvalidBackupDirectoryException("Meshary is not allowed to create that folder. " + PERMISSION_HINT);
        } catch (IOException | RuntimeException failure) {
            throw new InvalidBackupDirectoryException(create ? "Meshary could not create that folder."
                    : "That folder does not exist.");
        }
        if (!Files.isDirectory(real)) {
            throw new InvalidBackupDirectoryException("That path is not a folder.");
        }
        requireSeparateFromLibrary(real);
        try {
            Files.delete(Files.createTempFile(real, ".meshary-write-test", ""));
        } catch (IOException | RuntimeException unwritable) {
            throw new InvalidBackupDirectoryException("Meshary cannot write to that folder. " + PERMISSION_HINT);
        }
        return real;
    }

    private void requireSeparateFromLibrary(Path folder) {
        for (var library : new Path[] {dataDirectory, blobs.filesDirectory()}) {
            if (folder.startsWith(library) || library.startsWith(folder)) {
                throw new InvalidBackupDirectoryException(
                        "Choose a folder separate from where Meshary keeps its data and files.");
            }
        }
    }

    private BackupInfo create(Path root) throws IOException {
        removeStale(root);
        // Names have a one-second resolution; a backup that starts in the same second as the last one takes the next free second.
        var moment = Instant.now();
        while (Files.exists(root.resolve(PREFIX + STAMP.format(moment)))) {
            moment = moment.plusSeconds(1);
        }
        var stamp = STAMP.format(moment);
        var partial = root.resolve(PREFIX + stamp + PARTIAL);
        var target = root.resolve(PREFIX + stamp);
        var previous = list(root).stream().findFirst().map(info -> root.resolve(info.name())).orElse(null);
        Files.createDirectory(partial);
        try {
            var snapshot = Files.createDirectory(partial.resolve("database")).resolve("meshary.db");
            database.execute("VACUUM INTO ?", snapshot.toString());
            var copied = copyFiles(snapshot, partial.resolve("files"), previous == null ? null : previous.resolve("files"));
            copyThumbnails(partial.resolve("thumbnails"));
            var info = new BackupInfo(target.getFileName().toString(), Instant.now().toString(), copied.files(), copied.bytes(),
                    copied.problems());
            Files.writeString(partial.resolve("manifest.json"), JSON.writeValueAsString(Map.of(
                    "format", 1, "createdAt", info.createdAt(), "appVersion", version(), "schemaVersion", schemaVersion(),
                    "files", info.files(), "bytes", info.bytes(), "problemFiles", info.problemFiles())));
            Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
            return info;
        } catch (IOException | RuntimeException failure) {
            deleteTree(partial);
            throw failure;
        }
    }

    private record Copied(int files, long bytes, int problems) {}

    /** Copies the stored files the snapshot refers to; a file already in the previous backup is linked, not copied again. */
    private Copied copyFiles(Path snapshot, Path destination, @Nullable Path earlier) throws IOException {
        var files = 0;
        var bytes = 0L;
        var problems = 0;
        for (var blob : referenced(snapshot)) {
            if (!"READY".equals(blob.state()) || !copyOne(blob.owner(), blob.hash(), blob.size(), destination, earlier)) {
                problems++;
                continue;
            }
            files++;
            bytes += blob.size();
        }
        return new Copied(files, bytes, problems);
    }

    private boolean copyOne(String owner, String hash, long size, Path destination, @Nullable Path earlier) throws IOException {
        var source = blobs.locate(owner, hash);
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        var target = destination.resolve(owner).resolve(hash);
        Files.createDirectories(target.getParent());
        if (earlier != null) {
            var old = earlier.resolve(owner).resolve(hash);
            if (Files.isRegularFile(old, LinkOption.NOFOLLOW_LINKS) && Files.size(old) == size) {
                try {
                    Files.createLink(target, old);
                    return true;
                } catch (IOException | UnsupportedOperationException differentFilesystem) {
                    // Fall through to a real copy.
                }
            }
        }
        var digest = sha256();
        try (InputStream input = new DigestInputStream(Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS), digest)) {
            Files.copy(input, target);
        }
        if (Files.size(target) != size || !HexFormat.of().formatHex(digest.digest()).equals(hash)) {
            Files.delete(target);
            log.warn("A stored file did not match its recorded hash and was left out of the backup: owner={}", owner);
            return false;
        }
        return true;
    }

    private void copyThumbnails(Path destination) throws IOException {
        var source = dataDirectory.resolve("thumbnails");
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(@NonNull Path directory, @NonNull BasicFileAttributes attributes) throws IOException {
                Files.createDirectories(destination.resolve(source.relativize(directory).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(@NonNull Path file, @NonNull BasicFileAttributes attributes) throws IOException {
                if (attributes.isRegularFile()) {
                    Files.copy(file, destination.resolve(source.relativize(file).toString()));
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** The validated backup folder; throws when none is set or it is unusable. */
    Path root() {
        return validate(chosen().orElseThrow(BackupNotConfiguredException::new), false);
    }

    /** Backups and restores never overlap; true when the caller now holds the right to run one. */
    boolean acquire() {
        return running.compareAndSet(false, true);
    }

    void release() {
        running.set(false);
    }

    record Referenced(String owner, String hash, long size, String state) {}

    /** The stored files a snapshot refers to. */
    static List<Referenced> referenced(Path snapshot) throws IOException {
        var source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + snapshot.toUri().toASCIIString());
        source.setReadOnly(true);
        var found = new ArrayList<Referenced>();
        try (var connection = source.getConnection(); var statement = connection.createStatement();
                var rows = statement.executeQuery("SELECT DISTINCT b.owner_id, b.sha256, b.size_bytes, b.state FROM blobs b "
                        + "WHERE b.id IN (SELECT blob_id FROM revision_files)")) {
            while (rows.next()) {
                found.add(new Referenced(rows.getString(1), rows.getString(2), rows.getLong(3), rows.getString(4)));
            }
        } catch (java.sql.SQLException failure) {
            throw new IOException("The backup snapshot could not be read", failure);
        }
        return found;
    }

    /** The number of newest backups to keep, or null to keep them all. */
    public @Nullable Integer keep() {
        return settings.find(KEEP).map(Integer::valueOf).orElse(null);
    }

    /** Removes complete backups beyond the newest {@code keep}; the one just made is never among them. */
    private int prune(Path root, String justMade) {
        var keep = keep();
        if (keep == null) {
            return 0;
        }
        var removed = 0;
        var old = list(root).stream().skip(keep).filter(info -> !info.name().equals(justMade)).toList();
        for (var backup : old) {
            deleteTree(root.resolve(backup.name()));
            removed++;
        }
        return removed;
    }

    /** Complete backups, newest first. */
    List<BackupInfo> list(Path root) {
        var found = new ArrayList<BackupInfo>();
        try (var children = Files.newDirectoryStream(root, PREFIX + "*")) {
            for (var child : children) {
                var manifest = child.resolve("manifest.json");
                if (child.getFileName().toString().endsWith(PARTIAL) || !Files.isRegularFile(manifest)) {
                    continue;
                }
                try {
                    var json = JSON.readTree(Files.readString(manifest));
                    found.add(new BackupInfo(child.getFileName().toString(), json.path("createdAt").asString(),
                            json.path("files").asInt(), json.path("bytes").asLong(), json.path("problemFiles").asInt()));
                } catch (IOException | RuntimeException unreadable) {
                    log.warn("Skipped an unreadable backup manifest");
                }
            }
        } catch (IOException unreadable) {
            log.warn("Could not list the backup folder ({})", unreadable.getClass().getName());
        }
        found.sort(Comparator.comparing(BackupInfo::name).reversed());
        return found;
    }

    private static void removeStale(Path root) throws IOException {
        try (var children = Files.newDirectoryStream(root, PREFIX + "*" + PARTIAL)) {
            for (var stale : children) {
                deleteTree(stale);
            }
        }
    }

    private static void deleteTree(Path tree) {
        try {
            Files.walkFileTree(tree, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(@NonNull Path directory, IOException failure) throws IOException {
                    Files.delete(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            log.warn("Could not remove an incomplete backup folder");
        }
    }

    private String version() {
        var properties = build.getIfAvailable();
        return properties == null || properties.getVersion() == null ? "development" : properties.getVersion();
    }

    String schemaVersion() {
        var version = database.fetchOptional("SELECT version FROM flyway_schema_history WHERE success = 1 "
                + "ORDER BY installed_rank DESC LIMIT 1");
        return version.map(row -> String.valueOf(row.get(0))).orElse("unknown");
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
