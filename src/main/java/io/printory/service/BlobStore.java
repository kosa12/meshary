package io.printory.service;

import io.printory.exception.AccountNotFoundException;
import io.printory.exception.BlobNotFoundException;
import io.printory.exception.BlobStorageException;
import io.printory.exception.BlobTooLargeException;
import io.printory.model.StoredBlob;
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
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import org.jooq.DSLContext;
import org.jooq.Record6;
import org.jooq.Records;
import org.jooq.SelectConditionStep;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Service;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static io.printory.database.generated.Tables.BLOBS;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.selectOne;

@Service
@DependsOnDatabaseInitialization
public class BlobStore implements InitializingBean, HealthIndicator {

    private static final String RECEIVING = "RECEIVING";
    private static final String STAGING = "STAGING";
    private static final String READY = "READY";
    private static final String MISSING = "MISSING";
    private static final String BLOCKED = "BLOCKED";
    private static final int BUFFER_BYTES = 64 * 1024;
    private static final int RECOVERY_BATCH_SIZE = 100;
    private static final Pattern STORAGE_HASH = Pattern.compile("[0-9a-f]{64}");

    private final DSLContext database;
    private final Path dataDirectory;
    private final long maxBlobBytes;
    private final Object[] locks = IntStream.range(0, 32).mapToObj(_ -> new Object()).toArray();
    private Path modelsDirectory;

    public BlobStore(DSLContext database, @Value("${printory.data-dir}") String dataDirectory,
            @Value("${printory.storage.max-blob-bytes}") long maxBlobBytes) {
        if (maxBlobBytes < 1) {
            throw new IllegalArgumentException("The storage byte limit must be positive");
        }
        this.database = database;
        this.dataDirectory = Path.of(dataDirectory);
        this.maxBlobBytes = maxBlobBytes;
    }

    @Override
    public void afterPropertiesSet() throws IOException {
        modelsDirectory = dataDirectory.toRealPath().resolve("models");
        requireDirectory(modelsDirectory, true);
        String cursor = "";
        while (true) {
            var batch = rows().and(BLOBS.ID.gt(cursor)).orderBy(BLOBS.ID).limit(RECOVERY_BATCH_SIZE)
                    .fetch(Records.mapping(BlobRow::new));
            if (batch.isEmpty()) {
                return;
            }
            for (var row : batch) {
                recover(row);
                cursor = row.id();
            }
        }
    }

    // The caller supplies the authorized owner and closes the input stream.
    public StoredBlob store(UUID ownerId, InputStream input) {
        var owner = ownerId.toString();
        if (!database.fetchExists(selectOne().from(ACCOUNTS).where(ACCOUNTS.ID.eq(owner)))) {
            throw new AccountNotFoundException();
        }
        var ticket = UUID.randomUUID().toString();
        var stage = stagingPath(owner, ticket);
        try {
            requireDirectory(modelsDirectory, false);
            requireDirectory(stage.getParent(), true);
        } catch (IOException failure) {
            throw new BlobStorageException(failure);
        }
        database.insertInto(BLOBS, BLOBS.ID, BLOBS.OWNER_ID, BLOBS.STATE, BLOBS.STAGING_ID)
                .values(ticket, owner, RECEIVING, ticket).execute();
        try {
            var content = receive(input, stage);
            synchronized (lock(owner, content.sha256())) {
                return finishReceipt(owner, ticket, stage, content);
            }
        } catch (IOException failure) {
            var unavailable = new BlobStorageException(failure);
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
                    markMissing(row);
                    throw new BlobNotFoundException();
                }
                return Files.newInputStream(target, READ, NOFOLLOW_LINKS);
            } catch (NoSuchFileException failure) {
                markMissing(row);
                throw new BlobNotFoundException();
            } catch (IOException failure) {
                throw new BlobStorageException(failure);
            }
        }
    }

    @Override
    public Health health() {
        return database.fetchExists(selectOne().from(BLOBS).where(BLOBS.STATE.in(MISSING, BLOCKED)))
                ? Health.down().build() : Health.up().build();
    }

    private StoredBlob finishReceipt(String owner, String ticket, Path stage, Content content) throws IOException {
        var existing = findByHash(owner, content.sha256());
        if (existing != null && (STAGING.equals(existing.state()) || BLOCKED.equals(existing.state()))) {
            recover(existing);
            existing = findByHash(owner, content.sha256());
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
                markMissing(existing);
            }
        }

        var id = existing == null ? ticket : existing.id();
        var reserved = new BlobRow(id, owner, content.sha256(), content.size(), ticket, STAGING);
        database.transaction(configuration -> {
            var sql = configuration.dsl();
            if (!id.equals(ticket)) {
                sql.deleteFrom(BLOBS).where(BLOBS.ID.eq(ticket).and(BLOBS.STATE.eq(RECEIVING))).execute();
            }
            sql.update(BLOBS).set(BLOBS.SHA256, content.sha256()).set(BLOBS.SIZE_BYTES, content.size())
                    .set(BLOBS.STATE, STAGING).set(BLOBS.STAGING_ID, ticket).where(BLOBS.ID.eq(id)).execute();
        });
        publish(reserved, stage);
        return reserved.summary();
    }

    private Content receive(InputStream input, Path stage) throws IOException {
        var digest = sha256();
        var buffer = new byte[BUFFER_BYTES];
        long size = 0;
        try (var channel = FileChannel.open(stage, CREATE_NEW, WRITE, NOFOLLOW_LINKS)) {
            var output = Channels.newOutputStream(channel);
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > maxBlobBytes - size) {
                    throw new BlobTooLargeException(maxBlobBytes);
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
                markMissing(row);
            }
            return;
        }

        var stage = stagingPath(row.owner(), row.stagingId());
        if (matchesContent(target, row)) {
            Files.deleteIfExists(stage);
            markReady(row);
        } else if (matchesContent(stage, row)) {
            if (attributes(target) == null) {
                publish(row, stage);
            } else {
                markBlocked(row);
            }
        } else {
            Files.deleteIfExists(stage);
            markMissing(row);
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
                markBlocked(row);
                throw new IOException("A conflicting blob destination already exists");
            }
            Files.deleteIfExists(stage);
        }
        markReady(row);
    }

    private void discardFailedReceipt(String owner, String ticket, boolean deleteStage, RuntimeException failure) {
        try {
            if (database.fetchExists(selectOne().from(BLOBS).where(BLOBS.ID.eq(ticket).and(BLOBS.STATE.eq(RECEIVING))))) {
                if (deleteStage) {
                    discardReceipt(owner, ticket);
                } else {
                    deleteReceiptRow(ticket);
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
        deleteReceiptRow(ticket);
    }

    private void deleteReceiptRow(String ticket) {
        database.deleteFrom(BLOBS).where(BLOBS.ID.eq(ticket).and(BLOBS.STATE.eq(RECEIVING))).execute();
    }

    private BlobRow findReady(String owner, String id) {
        return rows().and(BLOBS.OWNER_ID.eq(owner)).and(BLOBS.ID.eq(id)).and(BLOBS.STATE.eq(READY))
                .fetchOptional(Records.mapping(BlobRow::new)).orElseThrow(BlobNotFoundException::new);
    }

    private BlobRow findByHash(String owner, String hash) {
        return rows().and(BLOBS.OWNER_ID.eq(owner)).and(BLOBS.SHA256.eq(hash)).fetchOne(Records.mapping(BlobRow::new));
    }

    private SelectConditionStep<Record6<String, String, String, Long, String, String>> rows() {
        return database.select(BLOBS.ID, BLOBS.OWNER_ID, BLOBS.SHA256, BLOBS.SIZE_BYTES, BLOBS.STAGING_ID, BLOBS.STATE)
                .from(BLOBS).where(noCondition());
    }

    private void markReady(BlobRow row) {
        setState(row, READY);
    }

    private void markMissing(BlobRow row) {
        setState(row, MISSING);
    }

    private void markBlocked(BlobRow row) {
        database.update(BLOBS).set(BLOBS.STATE, BLOCKED).where(BLOBS.ID.eq(row.id())).execute();
    }

    private void setState(BlobRow row, String state) {
        database.update(BLOBS).set(BLOBS.STATE, state).setNull(BLOBS.STAGING_ID).where(BLOBS.ID.eq(row.id())).execute();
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

    private static void requireDirectory(Path path, boolean create) throws IOException {
        if (create) {
            try {
                Files.createDirectory(path);
            } catch (FileAlreadyExistsException ignored) {
                // Validate an existing path without following a symbolic link.
            }
        }
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
        if (!attributes.isDirectory()) {
            throw new IOException("A managed storage directory is invalid");
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return null;
        }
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

    private record BlobRow(String id, String owner, String sha256, Long size, String stagingId, String state) {
        StoredBlob summary() {
            return new StoredBlob(UUID.fromString(id), sha256, size);
        }
    }
}
