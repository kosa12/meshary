package io.meshary.service;

import io.meshary.HttpIntegrationTest;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilesDirectoryTest extends HttpIntegrationTest {

    private static final String API = "/api/v1";
    private static final String BOUNDARY = "files-dir-test";
    private static final JsonMapper JSON = new JsonMapper();

    @TempDir
    static Path elsewhere;

    @DynamicPropertySource
    static void filesDirectory(DynamicPropertyRegistry registry) {
        registry.add("meshary.files-dir", elsewhere::toString);
    }

    @Test
    void storesFilesInTheConfiguredDirectoryAndShowsItToAdministrators() throws Exception {
        try (var admin = browser()) {
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post(API + "/auth/login", csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            var model = JSON.readTree(send(admin, post(API + "/models", csrf(admin), "title=Gear")).body());
            var data = new byte[64];
            Arrays.fill(data, (byte) 7);
            var body = new ByteArrayOutputStream();
            body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"original\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n").getBytes());
            body.writeBytes(data);
            body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes());
            var path = API + "/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString() + "/files/" + UUID.randomUUID();
            assertThat(send(admin, request(path).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                    .header("X-Meshary-Path", "part.stl").header("X-CSRF-TOKEN", csrf(admin))
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build()).statusCode()).isEqualTo(201);

            try (Stream<Path> stored = Files.walk(elsewhere.toRealPath())) {
                assertThat(stored.filter(Files::isRegularFile)).hasSize(1);
            }
            assertThat(dataDir.resolve("models")).doesNotExist();
            var overview = JSON.readTree(get(admin, API + "/admin/overview").body());
            assertThat(overview.path("filesDirectory").asString()).isEqualTo(elsewhere.toRealPath().toString());
        }
    }

    @Test
    void refusesToStartWithARelativeMissingOrWrongKindOfDirectory(@TempDir Path root) throws Exception {
        var file = Files.createFile(root.resolve("a-file"));
        for (var bad : new String[] {"relative/path", root.resolve("missing").toString(), file.toString()}) {
            assertThatThrownBy(() -> new BlobStore(null, null, root.toString(), bad, 1024).afterPropertiesSet())
                    .as(bad).isInstanceOf(IllegalStateException.class).hasMessageContaining("MESHARY_FILES_DIR");
        }
    }
}
