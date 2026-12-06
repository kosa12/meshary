package io.meshary.config;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyDatabaseTest {

    @Test
    void movesAPrintoryDatabaseWithItsLogFilesToTheNewName(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("printory.db"), "main");
        Files.writeString(folder.resolve("printory.db-wal"), "wal");
        Files.writeString(folder.resolve("printory.db-shm"), "shm");

        DatabaseConfiguration.adoptLegacyDatabase(folder);

        assertThat(folder.resolve("meshary.db")).hasContent("main");
        assertThat(folder.resolve("meshary.db-wal")).hasContent("wal");
        assertThat(folder.resolve("meshary.db-shm")).hasContent("shm");
        assertThat(folder.resolve("printory.db")).doesNotExist();
        assertThat(folder.resolve("printory.db-wal")).doesNotExist();
    }

    @Test
    void leavesEverythingAloneWhenTheNewDatabaseExistsOrNoOldOneDoes(@TempDir Path folder) throws Exception {
        DatabaseConfiguration.adoptLegacyDatabase(folder);
        assertThat(folder).isEmptyDirectory();

        Files.writeString(folder.resolve("meshary.db"), "new");
        Files.writeString(folder.resolve("printory.db"), "old");
        DatabaseConfiguration.adoptLegacyDatabase(folder);
        assertThat(folder.resolve("meshary.db")).hasContent("new");
        assertThat(folder.resolve("printory.db")).hasContent("old");
    }
}
