package io.printory.service;

import io.printory.PrintoryApplication;
import io.printory.exception.BlobNotFoundException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static io.printory.database.generated.Tables.BLOBS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlobRecoveryTest {

    @TempDir
    Path dataDir;

    @Test
    void restartReconcilesRecordedReceiptsAndLeavesUnrelatedFilesAlone() throws Exception {
        var owner = UUID.randomUUID();
        var receiving = UUID.randomUUID();
        var pending = UUID.randomUUID();
        var moved = UUID.randomUUID();
        var damaged = UUID.randomUUID();
        var truncated = UUID.randomUUID();
        var pendingBytes = bytes("staged, not moved");
        var movedBytes = bytes("moved before commit");
        var damagedBytes = bytes("expected bytes");
        var missingBytes = bytes("ready but removed");
        var directory = dataDir.resolve("models").resolve(owner.toString());
        UUID missing;

        try (var before = start()) {
            var database = before.getBean(DSLContext.class);
            database.insertInto(ACCOUNTS, ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE)
                    .values(owner.toString(), "recovery-owner", "storage-fixture", "USER").execute();
            var blob = before.getBean(BlobStore.class).store(owner, new ByteArrayInputStream(missingBytes));
            missing = blob.id();
            Files.delete(directory.resolve(blob.sha256()));

            database.insertInto(BLOBS, BLOBS.ID, BLOBS.OWNER_ID, BLOBS.STATE, BLOBS.STAGING_ID)
                    .values(receiving.toString(), owner.toString(), "RECEIVING", receiving.toString()).execute();
            Files.write(stage(directory, receiving), bytes("partial receipt"));
            stage(database, directory, owner, pending, pendingBytes);
            stage(database, directory, owner, moved, movedBytes);
            Files.move(stage(directory, moved), directory.resolve(hash(movedBytes)));
            stage(database, directory, owner, damaged, damagedBytes);
            Files.write(directory.resolve(hash(damagedBytes)), bytes("unrelated data"));
            stage(database, directory, owner, truncated, bytes("truncated blob fixture"));
            Files.write(stage(directory, truncated), bytes("truncated"));
            Files.writeString(directory.resolve("orphan.part"), "unknown file");
        }

        try (var after = start()) {
            var database = after.getBean(DSLContext.class);
            var store = after.getBean(BlobStore.class);
            assertThat(database.fetchCount(BLOBS.where(BLOBS.ID.eq(receiving.toString())))).isZero();
            assertThat(Files.exists(stage(directory, receiving))).isFalse();
            assertThat(Files.exists(stage(directory, pending))).isFalse();
            assertThat(Files.exists(stage(directory, moved))).isFalse();
            assertThat(Files.readAllBytes(stage(directory, damaged))).isEqualTo(damagedBytes);
            assertThat(Files.exists(stage(directory, truncated))).isFalse();
            try (var first = store.open(owner, pending); var second = store.open(owner, moved)) {
                assertThat(first.readAllBytes()).isEqualTo(pendingBytes);
                assertThat(second.readAllBytes()).isEqualTo(movedBytes);
            }
            assertThat(database.fetchCount(BLOBS.where(BLOBS.STATE.eq("MISSING")))).isEqualTo(2);
            assertThat(database.fetchCount(BLOBS.where(BLOBS.STATE.eq("BLOCKED")))).isEqualTo(1);
            assertThatThrownBy(() -> store.open(owner, missing)).isInstanceOf(BlobNotFoundException.class);
            assertThatThrownBy(() -> store.open(owner, damaged)).isInstanceOf(BlobNotFoundException.class);
            assertThatThrownBy(() -> store.open(owner, truncated)).isInstanceOf(BlobNotFoundException.class);
            assertThat(Files.readString(directory.resolve(hash(damagedBytes)))).isEqualTo("unrelated data");
            assertThat(Files.readString(directory.resolve("orphan.part"))).isEqualTo("unknown file");
            assertThat(store.health().getStatus().getCode()).isEqualTo("DOWN");
            assertThat(database.fetchCount(BLOBS.where(BLOBS.STAGING_ID.isNotNull()))).isEqualTo(1);
        }
    }

    private ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(PrintoryApplication.class)
                .run("--server.address=127.0.0.1", "--server.port=0", "--printory.data-dir=" + dataDir);
    }

    private static void stage(DSLContext database, Path directory, UUID owner, UUID id, byte[] content) throws Exception {
        database.insertInto(BLOBS, BLOBS.ID, BLOBS.OWNER_ID, BLOBS.STATE, BLOBS.STAGING_ID, BLOBS.SHA256, BLOBS.SIZE_BYTES)
                .values(id.toString(), owner.toString(), "STAGING", id.toString(), hash(content), (long) content.length)
                .execute();
        Files.write(stage(directory, id), content);
    }

    private static Path stage(Path directory, UUID ticket) {
        return directory.resolve(ticket + ".part");
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String hash(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
