package io.meshary.admin;

import io.meshary.HttpIntegrationTest;
import io.meshary.model.AdminOverview.LibraryUsage;
import io.meshary.model.UploadPath;
import io.meshary.service.BlobStore;
import io.meshary.service.DraftFiles;
import java.io.ByteArrayInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.UUID;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class AdminOverviewTest extends HttpIntegrationTest {

    private static final String OVERVIEW = "/api/v1/admin/overview";
    private static final String MODELS = "/api/v1/models";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final JsonMapper JSON = new JsonMapper();

    @Autowired
    private DraftFiles draftFiles;

    @Autowired
    private BlobStore blobs;

    @Autowired
    private DSLContext database;

    @Autowired
    private ObjectProvider<BuildProperties> buildProperties;

    @Test
    void showsAdminOnlyTotalsWithDeduplicationUnreferencedBytesAndMissingOriginals() throws Exception {
        try (var admin = browser(); var member = browser(); var anonymous = browser()) {
            signInOwner(admin);
            assertProblem(get(anonymous, OVERVIEW), 401, "authentication_required");

            var empty = read(get(admin, OVERVIEW), 200);
            var build = buildProperties.getIfAvailable();
            var version = build == null ? null : build.getVersion();
            assertThat(empty.path("version").asString()).isEqualTo(version == null ? "development" : version);
            assertThat(empty.path("databaseStatus").asString()).isEqualTo("UP");
            assertThat(empty.path("filesDirectory").asString()).isEqualTo(dataDir.toRealPath().resolve("models").toString());
            assertThat(empty.path("usableDiskBytes").isIntegralNumber()).isTrue();
            assertThat(empty.path("usableDiskBytes").asLong()).isNotNegative();
            assertUsage(empty, new LibraryUsage(1, 0, 0, 0, 0, 0));

            var account = read(submit(admin, "/api/v1/admin/accounts",
                    "username=private-member&password=" + PASSWORD + "&role=USER"), 201);
            assertThat(submit(member, LOGIN, "username=private-member&password=" + PASSWORD).statusCode()).isEqualTo(204);
            assertProblem(get(member, OVERVIEW), 403, "operation_forbidden");

            var model = read(submit(member, MODELS, "title=Private+fixture"), 201);
            var ownerId = UUID.fromString(account.path("id").asString());
            var modelId = UUID.fromString(model.path("id").asString());
            var draftId = UUID.fromString(model.path("draftId").asString());
            var data = "shared".getBytes(UTF_8);
            var original = blobs.store(ownerId, new ByteArrayInputStream(data));
            blobs.store(ownerId, new ByteArrayInputStream(new byte[9]));
            var first = draftFiles.attach(ownerId, modelId, draftId, UUID.randomUUID(),
                    UploadPath.parse("private-gear.stl"), new ByteArrayInputStream(data));
            draftFiles.attach(ownerId, modelId, draftId, UUID.randomUUID(),
                    UploadPath.parse("private-copy.stl"), new ByteArrayInputStream(data));

            var populated = get(admin, OVERVIEW);
            assertThat(populated.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
            assertThat(populated.body()).doesNotContain("private-member", "Private fixture", "private-gear.stl",
                    ownerId.toString(), modelId.toString(), original.sha256());
            // The files location is shown to administrators on purpose, so the data directory prefix is expected.
            assertUsage(read(populated, 200), new LibraryUsage(2, 1, 2, 12, 15, 0));

            Files.delete(dataDir.resolve("models").resolve(ownerId.toString()).resolve(original.sha256()));
            assertProblem(get(member, MODELS + "/" + modelId + "/drafts/" + draftId + "/files/" + first.id()),
                    404, "blob_not_found");
            assertUsage(read(get(admin, OVERVIEW), 200), new LibraryUsage(2, 1, 2, 12, 9, 1));
            var publicHealth = read(get(anonymous, "/actuator/health"), 503);
            assertThat(publicHealth.path("status").asString()).isEqualTo("DOWN");
            assertThat(publicHealth.size()).isEqualTo(publicHealth.has("groups") ? 2 : 1);

            assertThat(send(member, request(MODELS + "/" + modelId).header("X-CSRF-TOKEN", csrf(member))
                    .DELETE().build()).statusCode()).isEqualTo(204);
            assertUsage(read(get(admin, OVERVIEW), 200), new LibraryUsage(2, 0, 0, 0, 9, 1));
        }
    }

    @Test
    void keepsLibraryTotalsWhenDiskMeasurementFailsAndReportsUnavailableStatisticsSafely() throws Exception {
        try (var admin = browser()) {
            signInOwner(admin);
            var normal = read(get(admin, OVERVIEW), 200);
            var models = dataDir.resolve("models");
            var temporary = Files.move(models, dataDir.resolve("models-fixture-away"));
            try {
                var degraded = read(get(admin, OVERVIEW), 200);
                assertThat(degraded.path("usableDiskBytes").isNull()).isTrue();
                assertThat(degraded.path("library")).isEqualTo(normal.path("library"));
            } finally {
                Files.move(temporary, models);
            }

            database.execute("ALTER TABLE revision_files RENAME TO unavailable_revision_files");
            try {
                var response = get(admin, OVERVIEW);
                assertProblem(response, 503, "admin_statistics_unavailable");
                assertThat(response.body()).doesNotContain("revision_files", "SQL", dataDir.toString());
            } finally {
                database.execute("ALTER TABLE unavailable_revision_files RENAME TO revision_files");
            }
            assertThat(read(get(admin, OVERVIEW), 200).path("library")).isEqualTo(normal.path("library"));
        }
    }

    private void signInOwner(HttpClient client) throws Exception {
        if (read(get(client, SETUP), 200).path("required").asBoolean()) {
            read(submit(client, SETUP, CREDENTIALS), 201);
        }
        assertThat(submit(client, LOGIN, CREDENTIALS).statusCode()).isEqualTo(204);
    }

    private HttpResponse<String> submit(HttpClient client, String path, String fields) throws Exception {
        return send(client, post(path, csrf(client), fields));
    }

    private static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }

    private static void assertUsage(JsonNode overview, LibraryUsage expected) {
        assertThat(JSON.treeToValue(overview.path("library"), LibraryUsage.class)).isEqualTo(expected);
    }
}
