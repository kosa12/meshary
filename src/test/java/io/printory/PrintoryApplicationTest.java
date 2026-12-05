package io.printory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.regex.Pattern;
import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import static io.printory.database.generated.Tables.PRINTORY_DATABASE_PROBE;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class PrintoryApplicationTest {

    @TempDir
    static Path dataDir;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("printory.data-dir", dataDir::toString);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private DSLContext database;

    @Autowired
    private Flyway flyway;

    @Test
    void migratesTheRuntimeDatabaseAndQueriesItWithGeneratedJooqCode() {
        assertThat(dataDir.resolve("database/printory.db")).isRegularFile();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("1");
        assertThat(database.select(PRINTORY_DATABASE_PROBE.MARKER).from(PRINTORY_DATABASE_PROBE)
                .fetchSingle().value1()).isEqualTo("printory");
    }

    @Test
    void configuresEachPhysicalSqliteConnection() throws SQLException {
        try (var first = dataSource.getConnection(); var second = dataSource.getConnection()) {
            for (var connection : new Connection[]{first, second}) {
                try (var statement = connection.createStatement()) {
                    assertThat(statement.executeQuery("PRAGMA journal_mode").getString(1)).isEqualTo("wal");
                    assertThat(statement.executeQuery("PRAGMA synchronous").getInt(1)).isEqualTo(1);
                    assertThat(statement.executeQuery("PRAGMA foreign_keys").getInt(1)).isEqualTo(1);
                    assertThat(statement.executeQuery("PRAGMA busy_timeout").getInt(1)).isEqualTo(5000);
                }
            }
        }
    }

    @Test
    void servesFrontendAndItsCompiledModule() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var home = get(client, "/");
            assertThat(home.statusCode()).isEqualTo(200);
            assertThat(home.body()).contains("<title>Printory</title>");

            var module = Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(home.body());
            assertThat(module.find()).as("compiled Vite entry point").isTrue();
            var asset = get(client, module.group(1));
            assertThat(asset.statusCode()).isEqualTo(200);
            assertThat(asset.headers().firstValue("Content-Type").orElseThrow()).contains("javascript");
            assertThat(asset.body()).contains("A self-hosted library for your 3D-printable models.");
            assertThat(get(client, "/assets/missing.js").statusCode()).isEqualTo(404);
        }
    }

    @Test
    void reportsHealthWithoutExposingEnvironment() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var health = get(client, "/actuator/health");
            assertThat(health.statusCode()).isEqualTo(200);
            var status = new JsonMapper().readTree(health.body());
            assertThat(status.path("status").asString()).isEqualTo("UP");
            assertThat(status.has("components")).isFalse();
            assertThat(get(client, "/actuator/env").statusCode()).isEqualTo(404);
        }
    }

    private HttpResponse<String> get(HttpClient client, String path) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
