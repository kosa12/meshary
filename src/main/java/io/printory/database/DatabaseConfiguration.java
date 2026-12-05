package io.printory.database;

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
    DatabaseDirectory databaseDirectory(@Value("${printory.data-dir}") String root) throws IOException {
        var directory = Files.createDirectories(Path.of(root).toAbsolutePath().normalize());
        var channel = FileChannel.open(directory.resolve(".printory.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (channel.tryLock() != null) {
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
        throw new IllegalStateException("Printory data directory is already in use: " + directory);
    }

    @Bean
    HikariDataSource dataSource(DatabaseDirectory directory) throws IOException {
        var database = Files.createDirectories(directory.path().resolve("database")).resolve("printory.db");
        var config = new SQLiteConfig();
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        config.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        config.enforceForeignKeys(true);
        config.setBusyTimeout(5000);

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
