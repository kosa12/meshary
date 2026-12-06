package io.meshary.admin;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class BackupDefaultFolderTest extends BackupFixture {

    private static final Path DEFAULT = newFolder();

    @DynamicPropertySource
    static void defaultFolder(DynamicPropertyRegistry registry) {
        registry.add("meshary.backup-dir", DEFAULT::toString);
    }

    @Test
    void theDeploymentsFolderIsUsedUntilAnAdministratorChoosesAnother() throws Exception {
        try (var admin = browser()) {
            signInAdmin(admin);
            var status = read(get(admin, BACKUPS), 200);
            assertThat(status.path("directory").asString()).endsWith("meshary");
            assertThat(DEFAULT.resolve("meshary")).isDirectory();
            assertThat(backUp(admin).path("last").path("succeeded").asBoolean()).isTrue();
        }
    }

    private static Path newFolder() {
        try {
            return Files.createTempDirectory("meshary-default").toRealPath();
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
