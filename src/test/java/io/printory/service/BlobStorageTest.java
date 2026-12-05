package io.printory.service;

import io.printory.HttpIntegrationTest;
import io.printory.exception.BlobNotFoundException;
import io.printory.exception.BlobStorageException;
import io.printory.exception.BlobTooLargeException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static io.printory.database.generated.Tables.BLOBS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlobStorageTest extends HttpIntegrationTest {

    @Autowired
    private BlobStore store;

    @Autowired
    private DSLContext database;

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        registry.add("printory.storage.max-blob-bytes", () -> 16);
    }

    @Test
    void deduplicatesConcurrentWritesWithinOneOwnerAndRestrictsReads() throws Exception {
        var owner = account();
        var other = account();
        var bytes = "abc".getBytes(StandardCharsets.UTF_8);
        var first = CompletableFuture.supplyAsync(() -> store.store(owner, new ByteArrayInputStream(bytes)));
        var second = CompletableFuture.supplyAsync(() -> store.store(owner, new ByteArrayInputStream(bytes)));
        var original = first.get();
        assertThat(second.get()).isEqualTo(original);
        assertThat(original.sizeBytes()).isEqualTo(3);
        assertThat(original.sha256()).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(database.fetchCount(BLOBS.where(BLOBS.OWNER_ID.eq(owner.toString())))).isEqualTo(1);
        assertThat(ownerDirectory(owner).toFile().list()).containsExactly(original.sha256());

        var otherCopy = store.store(other, new ByteArrayInputStream(bytes));
        assertThat(otherCopy.sha256()).isEqualTo(original.sha256());
        assertThat(otherCopy.id()).isNotEqualTo(original.id());
        assertThat(Files.isSameFile(ownerDirectory(owner).resolve(original.sha256()),
                ownerDirectory(other).resolve(otherCopy.sha256()))).isFalse();
        assertThatThrownBy(() -> store.open(other, original.id())).isInstanceOf(BlobNotFoundException.class);
        try (var input = store.open(owner, original.id())) {
            assertThat(input.readAllBytes()).isEqualTo(bytes);
        }
    }

    @Test
    void discardsOversizedAndInterruptedReceiptsWithoutChangingStoredBytes() throws Exception {
        var owner = account();
        var original = new byte[16];
        var stored = store.store(owner, new ByteArrayInputStream(original));
        assertThat(stored.sizeBytes()).isEqualTo(16);
        assertThatThrownBy(() -> store.store(owner, new ByteArrayInputStream(new byte[17])))
                .isInstanceOf(BlobTooLargeException.class);

        try (var broken = new SequenceInputStream(new ByteArrayInputStream(new byte[]{1, 2}), new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Fixture stream disconnected");
            }
        })) {
            assertThatThrownBy(() -> store.store(owner, broken)).isInstanceOf(BlobStorageException.class);
        }

        assertThat(ownerDirectory(owner).toFile().list()).containsExactly(stored.sha256());
        assertThat(database.fetchCount(BLOBS.where(BLOBS.OWNER_ID.eq(owner.toString())))).isEqualTo(1);
        try (var input = store.open(owner, stored.id())) {
            assertThat(input.readAllBytes()).isEqualTo(original);
        }
        assertThat(store.store(owner, new ByteArrayInputStream(new byte[]{1, 2})).id()).isNotEqualTo(stored.id());
    }

    @Test
    void marksLostBytesUnhealthyAndRepairsTheSameBlobIdOnReingest() throws Exception {
        var owner = account();
        var bytes = new byte[]{3, 5, 7};
        var original = store.store(owner, new ByteArrayInputStream(bytes));
        Files.delete(ownerDirectory(owner).resolve(original.sha256()));

        assertThatThrownBy(() -> store.open(owner, original.id())).isInstanceOf(BlobNotFoundException.class);
        try (var client = HttpClient.newHttpClient()) {
            assertThat(get(client, "/actuator/health").statusCode()).isEqualTo(503);
            assertThat(store.store(owner, new ByteArrayInputStream(bytes))).isEqualTo(original);
            assertThat(get(client, "/actuator/health").statusCode()).isEqualTo(200);
        }
        try (var input = store.open(owner, original.id())) {
            assertThat(input.readAllBytes()).isEqualTo(bytes);
        }
    }

    @Test
    void refusesSymlinkDirectoriesAndDoesNotReplaceConflictingDestinations() throws Exception {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        var outside = Files.createDirectory(dataDir.resolve("outside-storage"));
        var owner = account();
        Files.createSymbolicLink(ownerDirectory(owner), outside);
        assertThatThrownBy(() -> store.store(owner, new ByteArrayInputStream(new byte[]{9})))
                .isInstanceOf(BlobStorageException.class);
        assertThat(outside.toFile().list()).isEmpty();
        assertThat(database.fetchCount(BLOBS.where(BLOBS.OWNER_ID.eq(owner.toString())))).isZero();

        var separateOwner = account();
        var stored = store.store(separateOwner, new ByteArrayInputStream(new byte[]{9}));
        var target = ownerDirectory(separateOwner).resolve(stored.sha256());
        var outsideFile = Files.write(outside.resolve("unrelated"), new byte[]{7});
        Files.delete(target);
        Files.createSymbolicLink(target, outsideFile);
        assertThatThrownBy(() -> store.open(separateOwner, stored.id())).isInstanceOf(BlobNotFoundException.class);
        assertThatThrownBy(() -> store.store(separateOwner, new ByteArrayInputStream(new byte[]{9})))
                .isInstanceOf(BlobStorageException.class);
        assertThat(Files.isSymbolicLink(target)).isTrue();
        assertThat(Files.readAllBytes(outsideFile)).containsExactly((byte) 7);
        Files.delete(target);
        assertThat(store.store(separateOwner, new ByteArrayInputStream(new byte[]{9}))).isEqualTo(stored);
    }

    private UUID account() {
        var id = UUID.randomUUID();
        database.insertInto(ACCOUNTS, ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE)
                .values(id.toString(), id.toString(), "storage-fixture", "USER").execute();
        return id;
    }

    private Path ownerDirectory(UUID owner) {
        return dataDir.resolve("models").resolve(owner.toString());
    }
}
