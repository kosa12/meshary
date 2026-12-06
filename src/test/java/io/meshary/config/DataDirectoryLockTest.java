package io.meshary.config;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataDirectoryLockTest {

    @TempDir
    Path root;

    @Test
    void createsTheDirectoryAndRefusesASecondOwnerUntilTheFirstCloses() throws Exception {
        var data = root.resolve("nested").resolve("data");
        var configuration = new DatabaseConfiguration();
        try (var first = configuration.databaseDirectory(data.toString(), "")) {
            assertThat(first.path()).isEqualTo(data.toAbsolutePath().normalize());
            assertThat(Files.exists(data.resolve(".meshary.lock"))).isTrue();
            assertThatThrownBy(() -> configuration.databaseDirectory(data.toString(), ""))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("already in use");
        }
        try (var again = configuration.databaseDirectory(data.toString(), "")) {
            assertThat(again.path()).isEqualTo(data.toAbsolutePath().normalize());
        }
    }

    @Test
    void failsClearlyWhenTheDataPathIsAFile() throws Exception {
        var file = Files.writeString(root.resolve("file"), "x");
        assertThatThrownBy(() -> new DatabaseConfiguration().databaseDirectory(file.toString(), ""))
                .isInstanceOf(java.io.IOException.class);
    }
}
