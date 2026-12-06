package io.meshary.admin;

import io.meshary.HttpIntegrationTest;
import io.meshary.model.UploadPath;
import io.meshary.service.DraftFiles;
import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.sqlite.SQLiteDataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class BackupTest extends HttpIntegrationTest {

    private static final String BACKUPS = "/api/v1/admin/backups";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private DraftFiles draftFiles;

    @Test
    void anAdministratorChoosesAFolderAndBacksUpTheWholeLibraryConsistently() throws Exception {
        var folder = Files.createTempDirectory("meshary-backups").toRealPath();
        try (var admin = browser(); var member = browser(); var anonymous = browser()) {
            assertProblem(get(anonymous, BACKUPS), 401, "authentication_required");
            assertThat(send(admin, post(SETUP, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(201);
            assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
            assertThat(send(admin, post("/api/v1/admin/accounts", csrf(admin),
                    "username=plain&password=" + PASSWORD + "&role=USER")).statusCode()).isEqualTo(201);
            assertThat(send(member, post(LOGIN, csrf(member), "username=plain&password=" + PASSWORD)).statusCode()).isEqualTo(204);
            assertProblem(get(member, BACKUPS), 403, "operation_forbidden");
            assertProblem(send(member, post(BACKUPS, csrf(member), "")), 403, "operation_forbidden");

            var empty = read(get(admin, BACKUPS), 200);
            assertThat(empty.path("directory").isNull()).isTrue();
            assertProblem(send(admin, post(BACKUPS, csrf(admin), "")), 409, "backup_directory_not_set");

            for (var bad : new String[] {"relative/path", dataDir.toString(), dataDir.resolve("models").toString()}) {
                assertProblem(send(admin, put(BACKUPS + "/directory", csrf(admin),
                        "directory=" + java.net.URLEncoder.encode(bad, UTF_8))), 400, "invalid_backup_directory");
            }
            var file = Files.createFile(folder.resolve("a-file"));
            assertProblem(send(admin, put(BACKUPS + "/directory", csrf(admin),
                    "directory=" + java.net.URLEncoder.encode(file.toString(), UTF_8))), 400, "invalid_backup_directory");
            Files.delete(file);
            assertThat(dataDir.resolve("meshary")).doesNotExist();

            // A folder that does not exist is created, and backups always go in a folder called meshary inside it.
            // A folder Meshary may not write in says so, with what to do about it.
            var locked = Files.createDirectory(folder.resolve("locked"));
            Files.setPosixFilePermissions(locked, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
            if (!Files.isWritable(locked)) {
                var refused = send(admin, put(BACKUPS + "/directory", csrf(admin),
                        "directory=" + java.net.URLEncoder.encode(locked.resolve("inside").toString(), UTF_8)));
                assertProblem(refused, 400, "invalid_backup_directory");
                assertThat(refused.body()).contains("not allowed to create that folder").contains("user 10001");
            }
            Files.setPosixFilePermissions(locked, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));

            var nested = folder.resolve("new").resolve("deeper");
            var created = read(send(admin, put(BACKUPS + "/directory", csrf(admin),
                    "directory=" + java.net.URLEncoder.encode(nested.toString(), UTF_8))), 200);
            assertThat(created.path("directory").asString()).isEqualTo(nested.resolve("meshary").toString());
            assertThat(nested.resolve("meshary")).isDirectory();
            var typedWithIt = read(send(admin, put(BACKUPS + "/directory", csrf(admin),
                    "directory=" + java.net.URLEncoder.encode(nested.resolve("meshary").toString(), UTF_8))), 200);
            assertThat(typedWithIt.path("directory").asString()).isEqualTo(nested.resolve("meshary").toString());

            var chosen = read(send(admin, put(BACKUPS + "/directory", csrf(admin),
                    "directory=" + java.net.URLEncoder.encode(folder.toString(), UTF_8))), 200);
            var root = folder.resolve("meshary");
            assertThat(chosen.path("directory").asString()).isEqualTo(root.toString());
            assertThat(chosen.path("backups").size()).isZero();

            var ownerId = UUID.fromString(JSON.readTree(get(admin, ME).body()).path("id").asString());
            var model = read(send(admin, post("/api/v1/models", csrf(admin), "title=Backed+up")), 201);
            var modelId = UUID.fromString(model.path("id").asString());
            var draftId = UUID.fromString(model.path("draftId").asString());
            var stored = draftFiles.attach(ownerId, modelId, draftId, UUID.randomUUID(), UploadPath.parse("gear.stl"),
                    new ByteArrayInputStream("gear bytes".getBytes(UTF_8)));
            assertThat(send(admin, post("/api/v1/models/" + modelId + "/drafts/" + draftId + "/publish", csrf(admin), ""))
                    .statusCode()).isEqualTo(201);
            Files.createDirectories(dataDir.resolve("thumbnails"));
            Files.writeString(dataDir.resolve("thumbnails").resolve("fixture.png"), "png");

            var first = backUp(admin);
            assertThat(first.path("last").path("succeeded").asBoolean()).isTrue();
            assertThat(first.path("backups").size()).isEqualTo(1);
            var name = first.path("backups").get(0).path("name").asString();
            assertThat(first.path("backups").get(0).path("files").asInt()).isEqualTo(1);
            assertThat(first.path("backups").get(0).path("problemFiles").asInt()).isZero();
            var backup = root.resolve(name);
            assertThat(Files.readString(backup.resolve("files").resolve(ownerId.toString()).resolve(stored.sha256()), UTF_8))
                    .isEqualTo("gear bytes");
            assertThat(Files.readString(backup.resolve("thumbnails").resolve("fixture.png"))).isEqualTo("png");
            assertThat(JSON.readTree(Files.readString(backup.resolve("manifest.json"))).path("schemaVersion").asString())
                    .isNotBlank();
            var snapshot = new SQLiteDataSource();
            snapshot.setUrl("jdbc:sqlite:" + backup.resolve("database").resolve("meshary.db").toUri().toASCIIString());
            try (var connection = snapshot.getConnection(); var rows = connection.createStatement()
                    .executeQuery("SELECT (SELECT count(*) FROM accounts), (SELECT count(*) FROM models)")) {
                rows.next();
                assertThat(rows.getInt(1)).isEqualTo(2);
                assertThat(rows.getInt(2)).isEqualTo(1);
            }

            // The next backup reuses the unchanged file instead of storing it twice, and an interrupted backup is cleaned up.
            Files.createDirectory(root.resolve("meshary-backup-19990101-000000.partial"));
            Thread.sleep(1100);
            var second = backUp(admin);
            assertThat(second.path("backups").size()).isEqualTo(2);
            var newest = root.resolve(second.path("backups").get(0).path("name").asString());
            assertThat(newest).isNotEqualTo(backup);
            assertThat(Files.isSameFile(newest.resolve("files").resolve(ownerId.toString()).resolve(stored.sha256()),
                    backup.resolve("files").resolve(ownerId.toString()).resolve(stored.sha256()))).isTrue();
            try (Stream<Path> children = Files.list(root)) {
                assertThat(children.map(path -> path.getFileName().toString())).noneMatch(entry -> entry.endsWith(".partial"));
            }

            // A stored file that is gone is reported, not hidden.
            Files.delete(dataDir.resolve("models").resolve(ownerId.toString()).resolve(stored.sha256()));
            Thread.sleep(1100);
            var damaged = backUp(admin);
            assertThat(damaged.path("backups").get(0).path("problemFiles").asInt()).isEqualTo(1);
            assertThat(damaged.path("last").path("message").asString()).contains("missing or damaged");

            // Removing the setting leaves the backups alone.
            var cleared = read(send(admin, put(BACKUPS + "/directory", csrf(admin), "directory=")), 200);
            assertThat(cleared.path("directory").isNull()).isTrue();
            assertThat(root.resolve(name)).exists();
        }
    }

    private java.net.http.HttpRequest put(String path, String token, String fields) {
        return request(path).header("Content-Type", "application/x-www-form-urlencoded").header("X-CSRF-TOKEN", token)
                .PUT(java.net.http.HttpRequest.BodyPublishers.ofString(fields)).build();
    }

    private JsonNode backUp(HttpClient admin) throws Exception {
        assertThat(send(admin, post(BACKUPS, csrf(admin), "")).statusCode()).isEqualTo(202);
        for (int attempt = 0; attempt < 100; attempt++) {
            var status = read(get(admin, BACKUPS), 200);
            if (!status.path("running").asBoolean() && !status.path("last").isNull()) {
                return status;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The backup did not finish");
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
