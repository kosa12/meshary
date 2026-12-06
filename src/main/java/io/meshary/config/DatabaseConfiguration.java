package io.meshary.config;

import io.meshary.service.PendingRestore;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

@Configuration(proxyBeanMethods = false)
class DatabaseConfiguration {

    @Bean
    DatabaseDirectory databaseDirectory(@Value("${meshary.data-dir}") String root,
            @Value("${meshary.files-dir:}") String filesDirectory) throws IOException {
        var directory = Files.createDirectories(Path.of(root).toAbsolutePath().normalize());
        var channel = FileChannel.open(directory.resolve(".meshary.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (channel.tryLock() != null) {
                // Under the lock and before the database is opened, so a restore the administrator asked for can swap it.
                PendingRestore.apply(directory, filesDirectory.trim());
                return new DatabaseDirectory(directory, channel);
            }
        } catch (OverlappingFileLockException ignored) {
            // Report the same message for a lock held in this JVM or another process.
        } catch (IOException | RuntimeException failure) {
            try {
                channel.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        channel.close();
        throw new IllegalStateException("Meshary data directory is already in use: " + directory);
    }

    /** Before the rename from Printory, the database was printory.db: keep using it rather than start an empty one. */
    static void adoptLegacyDatabase(Path folder) throws IOException {
        var current = folder.resolve("meshary.db");
        var legacy = folder.resolve("printory.db");
        if (Files.exists(current) || !Files.exists(legacy)) {
            return;
        }
        // The write-ahead log and shared-memory files belong to the database and move with it.
        for (var suffix : new String[]{"-wal", "-shm"}) {
            var sidecar = folder.resolve("printory.db" + suffix);
            if (Files.exists(sidecar)) {
                Files.move(sidecar, folder.resolve("meshary.db" + suffix));
            }
        }
        Files.move(legacy, current);
    }

    @Bean
    HikariDataSource dataSource(DatabaseDirectory directory) throws IOException {
        var folder = Files.createDirectories(directory.path().resolve("database"));
        var database = folder.resolve("meshary.db");
        adoptLegacyDatabase(folder);
        var config = new SQLiteConfig();
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        config.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        config.enforceForeignKeys(true);
        config.setBusyTimeout(5000);
        // A deferred transaction that upgrades from reading to writing fails at once when another writer commits first,
        // ignoring the busy timeout. Taking the write lock up front makes concurrent writers queue instead.
        config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);

        var sqlite = new SQLiteDataSource(config);
        sqlite.setUrl("jdbc:sqlite:" + database.toUri().toASCIIString());

        var pool = new HikariDataSource();
        pool.setDataSource(sqlite);
        pool.setMaximumPoolSize(4);
        pool.setMinimumIdle(1);
        pool.setConnectionTimeout(10000);
        return pool;
    }

    record DatabaseDirectory(Path path, FileChannel lockChannel) implements AutoCloseable {

        @Override
        public void close() throws IOException {
            lockChannel.close();
        }
    }
}
