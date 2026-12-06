package io.meshary.service;

import io.meshary.exception.AccountNotFoundException;
import io.meshary.exception.BlobNotFoundException;
import io.meshary.exception.BlobStorageException;
import io.meshary.exception.BlobTooLargeException;
import io.meshary.exception.StorageFullException;
import io.meshary.model.Ids;
import io.meshary.model.StoredBlob;
import io.meshary.repository.AccountRepository;
import io.meshary.repository.BlobRepository;
import io.meshary.repository.BlobRepository.BlobRow;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Service;

import static io.meshary.repository.BlobRepository.BLOCKED;
import static io.meshary.repository.BlobRepository.MISSING;
import static io.meshary.repository.BlobRepository.READY;
import static io.meshary.repository.BlobRepository.RECEIVING;
import static io.meshary.repository.BlobRepository.STAGING;
import static io.meshary.service.ManagedStorage.attributes;
import static io.meshary.service.ManagedStorage.requireDirectory;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

@Service
@DependsOnDatabaseInitialization
@Slf4j
public class BlobStore implements InitializingBean, HealthIndicator {

    private static final int BUFFER_BYTES = 64 * 1024;
    private static final int RECOVERY_BATCH_SIZE = 100;
    private static final Pattern STORAGE_HASH = Pattern.compile("[0-9a-f]{64}");

    private final BlobRepository blobs;
    private final AccountRepository accounts;
    private final Path dataDirectory;
    private final String configuredFilesDirectory;
    private final long maxBlobBytes;
    private final Object[] locks = IntStream.range(0, 32).mapToObj(_ -> new Object()).toArray();
    private Path modelsDirectory;

    public BlobStore(BlobRepository blobs, AccountRepository accounts, @Value("${meshary.data-dir}") String dataDirectory,
            @Value("${meshary.files-dir:}") String filesDirectory, @Value("${meshary.storage.max-blob-bytes}") long maxBlobBytes) {
        if (maxBlobBytes < 1) {
            throw new IllegalArgumentException("The storage byte limit must be positive");
        }
        this.blobs = blobs;
        this.accounts = accounts;
        this.dataDirectory = Path.of(dataDirectory);
        this.configuredFilesDirectory = filesDirectory.trim();
        this.maxBlobBytes = maxBlobBytes;
    }

    @Override
    public void afterPropertiesSet() throws IOException {
        if (configuredFilesDirectory.isEmpty()) {
            modelsDirectory = dataDirectory.toRealPath().resolve("models");
            requireDirectory(modelsDirectory, true);
        } else {
            modelsDirectory = customFilesDirectory(Path.of(configuredFilesDirectory));
        }
        String cursor = "";
        while (true) {
            var batch = blobs.scanAfter(cursor, RECOVERY_BATCH_SIZE);
            if (batch.isEmpty()) {
                return;
            }
            for (var row : batch) {
                recover(row);
                cursor = row.id();
            }
        }
    }

    /** A chosen files directory must already exist: a typo or an unmounted volume must not silently start an empty library. */
    private static Path customFilesDirectory(Path configured) throws IOException {
        if (!configured.isAbsolute()) {
            throw new IllegalStateException("MESHARY_FILES_DIR must be an absolute path");
        }
        if (!Files.isDirectory(configured)) {
            throw new IllegalStateException("MESHARY_FILES_DIR must be an existing directory: " + configured);
        }
        var real = configured.toRealPath();
        if (!Files.isWritable(real)) {
            throw new IllegalStateException("MESHARY_FILES_DIR is not writable: " + real);
        }
        requireDirectory(real, false);
        return real;
    }

    /** The stored file of an owner's blob (it may not exist); the owner and hash come from the database. */
    public Path locate(String owner, String sha256) {
        if (!STORAGE_HASH.matcher(sha256).matches()) {
            throw new IllegalStateException("Stored blob hash is invalid");
        }
        return ownerDirectory(owner).resolve(sha256);
    }

    /** Where model files are stored. */
    public Path filesDirectory() {
        return modelsDirectory;
    }

    // The caller supplies the authorized owner and closes the input stream.
    public StoredBlob store(UUID ownerId, InputStream input) {
        return store(ownerId, input, maxBlobBytes);
    }

    /** {@code limit} may only lower the deployment ceiling. */
    public StoredBlob store(UUID ownerId, InputStream input, long limit) {
        var allowed = Math.min(limit, maxBlobBytes);
        var owner = ownerId.toString();
        if (!accounts.existsById(ownerId)) {
            throw new AccountNotFoundException();
        }
        var ticket = Ids.next().toString();
        var stage = stagingPath(owner, ticket);
        try {
            requireDirectory(modelsDirectory, false);
            requireDirectory(stage.getParent(), true);
        } catch (IOException failure) {
            throw new BlobStorageException(failure);
        }
        blobs.beginReceipt(owner, ticket);
        try {
            var content = receive(input, stage, allowed);
            synchronized (lock(owner, content.sha256())) {
                var stored = finishReceipt(owner, ticket, stage, content);
                blobs.touch(stored.id().toString());
                return stored;
            }
        } catch (IOException failure) {
            RuntimeException unavailable = isDiskFull(failure) ? new StorageFullException(failure) : new BlobStorageException(failure);
            discardFailedReceipt(owner, ticket, !(failure instanceof FileAlreadyExistsException), unavailable);
            throw unavailable;
        } catch (RuntimeException failure) {
            discardFailedReceipt(owner, ticket, true, failure);
            throw failure;
        }
    }

    // The caller closes the returned stream.
    public InputStream open(UUID ownerId, UUID blobId) {
        var owner = ownerId.toString();
        var id = blobId.toString();
        var ready = findReady(owner, id);
        synchronized (lock(owner, ready.sha256())) {
            var row = findReady(owner, id);
            try {
                var target = blobPath(row);
                requireDirectory(modelsDirectory, false);
                requireDirectory(target.getParent(), false);
                if (!hasExpectedSize(target, row.size())) {
                    blobs.markMissing(row.id());
                    throw new BlobNotFoundException();
                }
                return Files.newInputStream(target, READ, NOFOLLOW_LINKS);
            } catch (NoSuchFileException failure) {
                blobs.markMissing(row.id());
                throw new BlobNotFoundException();
            } catch (IOException failure) {
                throw new BlobStorageException(failure);
            }
        }
    }

    @Override
    public Health health() {
        return blobs.hasUnavailableBlobs()
                ? Health.down().build() : Health.up().build();
    }

    /**
     * Deletes stored files that nothing refers to and that were last used before {@code cutoff}. The bytes go first, then the
     * row: a failure in between leaves a row without bytes, which the next run removes. A file that is referenced or was just
     * reused is never touched, and the database refuses to drop a referenced row.
     */
    public CleanupResult cleanUp(long cutoff) {
        int files = 0;
        long bytes = 0;
        int failures = 0;
        while (true) {
            var batch = blobs.findUnreferenced(cutoff, RECOVERY_BATCH_SIZE);
            int removed = 0;
            for (var row : batch) {
                try {
                    synchronized (lock(row.owner(), row.sha256())) {
                        var path = blobPath(row);
                        if (blobs.isStillUnreferenced(row.id(), cutoff)) {
                            Files.deleteIfExists(path);
                            if (blobs.deleteUnreferenced(row.id(), cutoff)) {
                                files++;
                                removed++;
                                bytes += row.size();
                            }
                        }
                    }
                } catch (IOException | RuntimeException failure) {
                    failures++;
                    log.warn("Could not remove an unused stored file: blob={} ({})", row.id(), failure.getClass().getName());
                }
            }
            if (batch.size() < RECOVERY_BATCH_SIZE || removed == 0) {
                return new CleanupResult(files, bytes, failures);
            }
        }
    }

    public record CleanupResult(int files, long bytes, int failures) {}

    public long usableSpace() throws IOException {
        requireDirectory(modelsDirectory, false);
        return Files.getFileStore(modelsDirectory).getUsableSpace();
    }

    private StoredBlob finishReceipt(String owner, String ticket, Path stage, Content content) throws IOException {
        var existing = blobs.findByHash(owner, content.sha256());
        if (existing != null && (STAGING.equals(existing.state()) || BLOCKED.equals(existing.state()))) {
            recover(existing);
            existing = blobs.findByHash(owner, content.sha256());
        }
        if (existing != null) {
            if (BLOCKED.equals(existing.state())) {
                throw new IOException("A conflicting blob destination already exists");
            }
            if (existing.size() != content.size()) {
                throw new IOException("Stored blob length conflicts with incoming content");
            }
            if (READY.equals(existing.state())) {
                if (hasExpectedSize(blobPath(existing), existing.size())) {
                    discardReceipt(owner, ticket);
                    return existing.summary();
                }
                blobs.markMissing(existing.id());
            }
        }

        var id = existing == null ? ticket : existing.id();
        var reserved = new BlobRow(id, owner, content.sha256(), content.size(), ticket, STAGING);
        blobs.reserve(reserved);
        publish(reserved, stage);
        return reserved.summary();
    }

    private static boolean isDiskFull(IOException failure) {
        return failure.getMessage() != null && failure.getMessage().contains("No space left on device");
    }

    private Content receive(InputStream input, Path stage, long allowed) throws IOException {
        var digest = sha256();
        var buffer = new byte[BUFFER_BYTES];
        long size = 0;
        try (var channel = FileChannel.open(stage, CREATE_NEW, WRITE, NOFOLLOW_LINKS)) {
            var output = Channels.newOutputStream(channel);
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > allowed - size) {
                    throw new BlobTooLargeException(allowed);
                }
                output.write(buffer, 0, count);
                digest.update(buffer, 0, count);
                size += count;
            }
            channel.force(true);
        }
        return new Content(HexFormat.of().formatHex(digest.digest()), size);
    }

    private void recover(BlobRow row) throws IOException {
        if (MISSING.equals(row.state())) {
            return;
        }
        requireDirectory(modelsDirectory, false);
        var ownerDirectory = ownerDirectory(row.owner());
        if (attributes(ownerDirectory) != null) {
            requireDirectory(ownerDirectory, false);
        }
        if (RECEIVING.equals(row.state())) {
            discardReceipt(row.owner(), row.id());
            return;
        }
        var target = blobPath(row);
        if (READY.equals(row.state())) {
            if (!hasExpectedSize(target, row.size())) {
                blobs.markMissing(row.id());
            }
            return;
        }

        var stage = stagingPath(row.owner(), row.stagingId());
        if (matchesContent(target, row)) {
            Files.deleteIfExists(stage);
            blobs.markReady(row.id());
        } else if (matchesContent(stage, row)) {
            if (attributes(target) == null) {
                publish(row, stage);
            } else {
                blobs.markBlocked(row.id());
            }
        } else {
            Files.deleteIfExists(stage);
            blobs.markMissing(row.id());
        }
    }

    private void publish(BlobRow row, Path stage) throws IOException {
        var target = blobPath(row);
        if (attributes(target) == null) {
            try {
                Files.move(stage, target, ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                // Both paths share a directory. The STAGING state bars reads until the move completes.
                Files.move(stage, target);
            }
        } else {
            if (!matchesContent(target, row)) {
                blobs.markBlocked(row.id());
                throw new IOException("A conflicting blob destination already exists");
            }
            Files.deleteIfExists(stage);
        }
        blobs.markReady(row.id());
    }

    private void discardFailedReceipt(String owner, String ticket, boolean deleteStage, RuntimeException failure) {
        try {
            if (blobs.hasReceivingTicket(ticket)) {
                if (deleteStage) {
                    discardReceipt(owner, ticket);
                } else {
                    blobs.deleteReceipt(ticket);
                }
            }
        } catch (IOException | RuntimeException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
        }
    }

    private void discardReceipt(String owner, String ticket) throws IOException {
        requireDirectory(modelsDirectory, false);
        var stage = stagingPath(owner, ticket);
        if (attributes(stage.getParent()) != null) {
            requireDirectory(stage.getParent(), false);
            Files.deleteIfExists(stage);
        }
        blobs.deleteReceipt(ticket);
    }

    private BlobRow findReady(String owner, String id) {
        return blobs.findReady(owner, id).orElseThrow(BlobNotFoundException::new);
    }

    private Object lock(String owner, String hash) {
        return locks[Math.floorMod(Objects.hash(owner, hash), locks.length)];
    }

    private Path ownerDirectory(String owner) {
        return modelsDirectory.resolve(UUID.fromString(owner).toString());
    }

    private Path stagingPath(String owner, String ticket) {
        return ownerDirectory(owner).resolve(UUID.fromString(ticket) + ".part");
    }

    private Path blobPath(BlobRow row) {
        if (!STORAGE_HASH.matcher(row.sha256()).matches()) {
            throw new IllegalStateException("Stored blob hash is invalid");
        }
        return ownerDirectory(row.owner()).resolve(row.sha256());
    }

    private static boolean hasExpectedSize(Path path, long size) throws IOException {
        var attributes = attributes(path);
        return attributes != null && attributes.isRegularFile() && attributes.size() == size;
    }

    private static boolean matchesContent(Path path, BlobRow row) throws IOException {
        if (!hasExpectedSize(path, row.size())) {
            return false;
        }
        var digest = sha256();
        try (var input = new DigestInputStream(Files.newInputStream(path, READ, NOFOLLOW_LINKS), digest)) {
            return input.transferTo(OutputStream.nullOutputStream()) == row.size()
                    && HexFormat.of().formatHex(digest.digest()).equals(row.sha256());
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unsupported) {
            throw new IllegalStateException("This runtime does not support SHA-256", unsupported);
        }
    }

    private record Content(String sha256, long size) {}
}
