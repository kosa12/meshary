package io.meshary.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;

/**
 * Applies a restore an administrator asked for, while Meshary is starting and before the database is opened (a SQLite
 * file cannot be swapped under a running server). It only ever adds files, and everything it replaces is moved to
 * {@code restore-previous/<time>/} rather than deleted. The database is swapped last, so a failure on the way leaves the
 * current library as it was. It never throws: the outcome is written to {@code restore-result.properties}.
 */
@Slf4j
public final class PendingRestore {

    public static final String MARKER = "restore-pending.properties";
    public static final String RESULT = "restore-result.properties";
    static final String PREVIOUS = "restore-previous";
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private PendingRestore() {}

    /** {@code filesDirectory} is the configured {@code MESHARY_FILES_DIR}, or empty for {@code <data>/models}. */
    public static void apply(Path dataDirectory, String filesDirectory) {
        var marker = dataDirectory.resolve(MARKER);
        if (!Files.exists(marker)) {
            return;
        }
        var backup = "unknown";
        try {
            var request = load(marker);
            var folder = Path.of(request.getProperty("backup", ""));
            backup = folder.getFileName() == null ? "unknown" : folder.getFileName().toString();
            log.warn("Restoring the library from the backup {}", backup);
            restore(dataDirectory, filesDirectory.isBlank() ? dataDirectory.resolve("models") : Path.of(filesDirectory), folder,
                    request.getProperty("note", ""));
            Files.delete(marker);
            log.warn("The restore from {} is complete. The previous database and thumbnails are in {}/", backup, PREVIOUS);
        } catch (IOException | RuntimeException failure) {
            log.error("The restore from {} failed; the current library was left as it was ({})", backup,
                    failure.getClass().getName(), failure);
            try {
                writeResult(dataDirectory, backup, false, "The restore failed and nothing was changed: " + brief(failure));
                Files.deleteIfExists(marker);
            } catch (IOException | RuntimeException ignored) {
                log.error("Could not record the failed restore");
            }
        }
    }

    private static void restore(Path data, Path files, Path backup, String note) throws IOException {
        var snapshot = backup.resolve("database").resolve("meshary.db");
        if (!Files.isRegularFile(backup.resolve("manifest.json")) || !Files.isRegularFile(snapshot)) {
            throw new IOException("The backup is no longer complete");
        }
        Files.createDirectories(files);
        copyFiles(backup.resolve("files"), files);

        var previous = Files.createDirectories(data.resolve(PREVIOUS).resolve(STAMP.format(Instant.now())));
        // Build the new database next to the old one, then swap with two renames: the window for a failure is tiny.
        var incoming = data.resolve("database.restoring");
        deleteTree(incoming);
        Files.createDirectory(incoming);
        Files.copy(snapshot, incoming.resolve("meshary.db"));

        var thumbnails = data.resolve("thumbnails");
        var incomingThumbnails = data.resolve("thumbnails.restoring");
        deleteTree(incomingThumbnails);
        copyTree(backup.resolve("thumbnails"), incomingThumbnails);

        var database = data.resolve("database");
        var oldDatabase = Files.exists(database) ? Files.move(database, previous.resolve("database")) : null;
        try {
            Files.move(incoming, database);
        } catch (IOException | RuntimeException failure) {
            if (oldDatabase != null) {
                Files.move(oldDatabase, database);
            }
            throw failure;
        }
        if (Files.exists(thumbnails)) {
            Files.move(thumbnails, previous.resolve("thumbnails"));
        }
        Files.move(incomingThumbnails, thumbnails);
        writeResult(data, backup.getFileName().toString(), true,
                note.isBlank() ? "The library was restored." : "The library was restored. " + note);
    }

    /** Copies only what is missing: stored files never change once written, so existing ones are kept. */
    private static void copyFiles(Path from, Path to) throws IOException {
        if (!Files.isDirectory(from, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (DirectoryStream<Path> owners = Files.newDirectoryStream(from)) {
            for (var owner : owners) {
                if (!isOwner(owner.getFileName().toString()) || !Files.isDirectory(owner, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try (DirectoryStream<Path> blobs = Files.newDirectoryStream(owner)) {
                    for (var blob : blobs) {
                        var name = blob.getFileName().toString();
                        var target = to.resolve(owner.getFileName().toString()).resolve(name);
                        if (!HASH.matcher(name).matches() || !Files.isRegularFile(blob, LinkOption.NOFOLLOW_LINKS)
                                || (Files.isRegularFile(target) && Files.size(target) == Files.size(blob))) {
                            continue;
                        }
                        Files.createDirectories(target.getParent());
                        var part = target.resolveSibling(UUID.randomUUID() + ".part");
                        try (InputStream in = Files.newInputStream(blob); OutputStream out = Files.newOutputStream(part)) {
                            in.transferTo(out);
                        }
                        Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
                    }
                }
            }
        }
    }

    private static boolean isOwner(String name) {
        try {
            return UUID.fromString(name).toString().equals(name);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.createDirectory(to);
        if (!Files.isDirectory(from, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var walk = Files.walk(from)) {
            for (var path : (Iterable<Path>) walk::iterator) {
                var target = to.resolve(from.relativize(path).toString());
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(target);
                } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.copy(path, target);
                }
            }
        }
    }

    private static void deleteTree(Path tree) throws IOException {
        if (!Files.exists(tree, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var walk = Files.walk(tree)) {
            for (var path : (Iterable<Path>) walk.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.delete(path);
            }
        }
    }

    private static Properties load(Path file) throws IOException {
        var properties = new Properties();
        try (var in = Files.newInputStream(file)) {
            properties.load(in);
        }
        return properties;
    }

    static void writeResult(Path data, String backup, boolean succeeded, String message) throws IOException {
        var properties = new Properties();
        properties.setProperty("backup", backup);
        properties.setProperty("at", Instant.now().toString());
        properties.setProperty("succeeded", Boolean.toString(succeeded));
        properties.setProperty("message", message);
        var part = data.resolve(RESULT + ".part");
        try (var out = Files.newOutputStream(part)) {
            properties.store(out, null);
        }
        Files.move(part, data.resolve(RESULT), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String brief(Exception failure) {
        var message = failure.getMessage();
        return message == null || message.length() > 160 ? failure.getClass().getSimpleName() : message;
    }
}
