package io.meshary.admin;

import io.meshary.HttpIntegrationTest;
import io.meshary.model.UploadPath;
import io.meshary.service.DraftFiles;
import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import io.meshary.service.AppShutdown;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/** Shared steps for the backup and restore tests: an administrator, a backup folder, a model with one file, a backup. */
abstract class BackupFixture extends HttpIntegrationTest {

    static final String BACKUPS = "/api/v1/admin/backups";
    static final String LOGIN = "/api/v1/auth/login";
    static final JsonMapper JSON = new JsonMapper();

    @Autowired
    DraftFiles draftFiles;

    /** Stands in for the real shutdown, so a test counts the stops instead of the test JVM exiting. */
    static final class RecordingShutdown implements AppShutdown {
        final AtomicInteger stops = new AtomicInteger();

        @Override
        public void stop() {
            stops.incrementAndGet();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Recording {
        @Bean
        @Primary
        RecordingShutdown recordingShutdown() {
            return new RecordingShutdown();
        }
    }

    void signInAdmin(HttpClient admin) throws Exception {
        if (read(get(admin, SETUP), 200).path("required").asBoolean()) {
            read(send(admin, post(SETUP, csrf(admin), CREDENTIALS)), 201);
        }
        assertThat(send(admin, post(LOGIN, csrf(admin), CREDENTIALS)).statusCode()).isEqualTo(204);
    }

    Path setFolder(HttpClient admin) throws Exception {
        var folder = Files.createTempDirectory("meshary-backups").toRealPath();
        read(send(admin, put(BACKUPS + "/directory", csrf(admin), "directory=" + URLEncoder.encode(folder.toString(), UTF_8))), 200);
        return folder.resolve("meshary");
    }

    /** A published model with one stored file; returns the stored file's hash and the owner. */
    record Library(UUID owner, String hash) {}

    Library addModel(HttpClient admin, String title, String content) throws Exception {
        var owner = UUID.fromString(JSON.readTree(get(admin, ME).body()).path("id").asString());
        var model = read(send(admin, post("/api/v1/models", csrf(admin), "title=" + title)), 201);
        var stored = draftFiles.attach(owner, UUID.fromString(model.path("id").asString()),
                UUID.fromString(model.path("draftId").asString()), UUID.randomUUID(), UploadPath.parse("part.stl"),
                new ByteArrayInputStream(content.getBytes(UTF_8)));
        assertThat(send(admin, post("/api/v1/models/" + model.path("id").asString() + "/drafts/" + model.path("draftId").asString()
                + "/publish", csrf(admin), "")).statusCode()).isEqualTo(201);
        return new Library(owner, stored.sha256());
    }

    JsonNode backUp(HttpClient admin) throws Exception {
        var before = read(get(admin, BACKUPS), 200).path("last").path("finishedAt").asString();
        assertThat(send(admin, post(BACKUPS, csrf(admin), "")).statusCode()).isEqualTo(202);
        return await(admin, status -> !status.path("running").asBoolean()
                && !status.path("last").path("finishedAt").asString().equals(before));
    }

    JsonNode await(HttpClient admin, Predicate<JsonNode> done) throws Exception {
        for (int attempt = 0; attempt < 150; attempt++) {
            var status = read(get(admin, BACKUPS), 200);
            if (done.test(status)) {
                return status;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out");
    }

    HttpRequest put(String path, String token, String fields) {
        return request(path).header("Content-Type", "application/x-www-form-urlencoded").header("X-CSRF-TOKEN", token)
                .PUT(HttpRequest.BodyPublishers.ofString(fields)).build();
    }

    static JsonNode read(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("Response: %s", response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }
}
