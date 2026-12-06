package io.printory.model;

import io.printory.HttpIntegrationTest;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

class ModelThumbnailTest extends HttpIntegrationTest {

    private static final String MODELS = "/api/v1/models";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final JsonMapper JSON = new JsonMapper();

    @Test
    void onlyIfMissingKeepsAnExistingThumbnailAndOtherwiseBehavesLikeASave() throws Exception {
        try (var admin = browser(); var member = browser()) {
            signInOwner(admin);
            var credentials = "username=thumbnail-auto&password=" + PASSWORD;
            read(submit(admin, "/api/v1/admin/accounts", credentials + "&role=USER"), 201);
            assertThat(submit(member, LOGIN, credentials).statusCode()).isEqualTo(204);
            var modelId = read(submit(member, MODELS, "title=Automatic"), 201).path("id").asString();
            var thumbnail = MODELS + "/" + modelId + "/thumbnail";
            var automatic = png(0xff1166aa);
            var chosen = png(0xffffaa11);

            var first = read(send(member, put(thumbnail + "?onlyIfMissing=true", csrf(member), automatic)), 200);
            assertThat(first.path("created").asBoolean()).isTrue();
            assertThumbnail(member, thumbnail, 0xff1166aa);

            var ignored = read(send(member, put(thumbnail + "?onlyIfMissing=true", csrf(member), chosen)), 200);
            assertThat(ignored.path("created").asBoolean()).isFalse();
            assertThat(ignored.path("updatedAt").asLong()).isEqualTo(first.path("updatedAt").asLong());
            assertThumbnail(member, thumbnail, 0xff1166aa);

            var replaced = read(send(member, put(thumbnail, csrf(member), chosen)), 200);
            assertThat(replaced.path("created").asBoolean()).isTrue();
            assertThumbnail(member, thumbnail, 0xffffaa11);
            assertThat(read(send(member, put(thumbnail + "?onlyIfMissing=true", csrf(member), automatic)), 200)
                    .path("created").asBoolean()).isFalse();
            assertThumbnail(member, thumbnail, 0xffffaa11);

            assertProblem(send(member, put(MODELS + "/" + java.util.UUID.randomUUID() + "/thumbnail?onlyIfMissing=true", csrf(member), automatic)),
                    404, "model_not_found");
            assertProblem(send(admin, put(thumbnail + "?onlyIfMissing=true", csrf(admin), automatic)), 404, "model_not_found");
            assertProblem(send(member, put(thumbnail + "?onlyIfMissing=true", csrf(member), new byte[]{1, 2, 3})), 400, "invalid_thumbnail");
        }
    }

    @Test
    void onlyTheModelOwnerCanSaveAndReadItsThumbnail() throws Exception {
        try (var admin = browser(); var member = browser(); var anonymous = browser()) {
            signInOwner(admin);
            var credentials = "username=thumbnail-member&password=" + PASSWORD;
            var memberAccount = read(submit(admin, "/api/v1/admin/accounts", credentials + "&role=USER"), 201);
            assertThat(submit(member, LOGIN, credentials).statusCode()).isEqualTo(204);
            var model = read(submit(member, MODELS, "title=Private+thumbnail"), 201);
            var modelId = model.path("id").asString();
            var thumbnail = MODELS + "/" + modelId + "/thumbnail";
            var ownerId = memberAccount.path("id").asString();
            var file = dataDir.resolve("thumbnails").resolve(ownerId).resolve(modelId + ".png");

            var blue = png(0xff1166aa);
            assertThat(model.path("thumbnailUpdatedAt").isNull()).isTrue();
            assertProblem(get(member, thumbnail), 404, "thumbnail_not_found");
            assertProblem(get(anonymous, thumbnail), 401, "authentication_required");
            assertProblem(get(admin, thumbnail), 404, "model_not_found");
            assertProblem(send(admin, put(thumbnail, csrf(admin), new byte[0])), 404, "model_not_found");
            assertProblem(send(member, put(thumbnail, null, blue)), 403, "csrf_validation_failed");

            var saved = read(send(member, put(thumbnail, csrf(member), blue)), 200);
            var version = saved.path("updatedAt").asLong();
            assertThat(version).isPositive();
            assertThat(read(get(member, MODELS), 200).path("items").get(0).path("thumbnailUpdatedAt").asLong())
                    .isEqualTo(version);
            assertThat(read(get(member, MODELS + "/" + modelId), 200).path("thumbnailUpdatedAt").asLong())
                    .isEqualTo(version);
            assertThat(Files.isRegularFile(file)).isTrue();
            assertThumbnail(member, thumbnail, 0xff1166aa);

            assertProblem(send(member, put(thumbnail, csrf(member), "<svg/>".getBytes(UTF_8))), 400, "invalid_thumbnail");
            assertProblem(send(member, put(thumbnail, csrf(member), new byte[1024 * 1024 + 1])), 413, "thumbnail_too_large");
            assertThumbnail(member, thumbnail, 0xff1166aa);

            assertThat(send(member, request(MODELS + "/" + modelId).header("X-CSRF-TOKEN", csrf(member))
                    .DELETE().build()).statusCode()).isEqualTo(204);
            assertThat(file).doesNotExist();
            assertProblem(get(member, thumbnail), 404, "model_not_found");
        }
    }

    @Test
    void aFailedFilesystemReplacementPreservesTheCurrentThumbnailAndCanBeRetried() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var identity = read(get(owner, ME), 200).path("id").asString();
            var modelId = read(submit(owner, MODELS, "title=Thumbnail+replacement"), 201).path("id").asString();
            var thumbnail = MODELS + "/" + modelId + "/thumbnail";

            read(send(owner, put(thumbnail, csrf(owner), png(0xff1166aa))), 200);
            var staging = dataDir.resolve("thumbnails").resolve(identity).resolve(modelId + ".png.pending");
            Files.createDirectory(staging);
            var blocker = Files.writeString(staging.resolve("fixture"), "blocks replacement");
            var orange = png(0xffffaa11);
            try {
                assertProblem(send(owner, put(thumbnail, csrf(owner), orange)), 503, "thumbnail_storage_unavailable");
                assertThumbnail(owner, thumbnail, 0xff1166aa);
            } finally {
                Files.delete(blocker);
                Files.delete(staging);
            }

            read(send(owner, put(thumbnail, csrf(owner), orange)), 200);
            assertThumbnail(owner, thumbnail, 0xffffaa11);
            assertThat(staging).doesNotExist();
        }
    }

    @Test
    void unusableStoredFilesAreTreatedAsMissingAndStaleStagingDoesNotBlockDeletion() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var identity = read(get(owner, ME), 200).path("id").asString();
            var modelId = read(submit(owner, MODELS, "title=Unusable+thumbnail"), 201).path("id").asString();
            var thumbnail = MODELS + "/" + modelId + "/thumbnail";
            read(send(owner, put(thumbnail, csrf(owner), png(0xff1166aa))), 200);
            var file = dataDir.resolve("thumbnails").resolve(identity).resolve(modelId + ".png");
            var elsewhere = Files.writeString(dataDir.resolve("elsewhere.png"), "outside the thumbnail directory");

            Files.delete(file);
            Files.createSymbolicLink(file, elsewhere);
            assertProblem(get(owner, thumbnail), 404, "thumbnail_not_found");
            assertThat(read(get(owner, MODELS + "/" + modelId), 200).path("thumbnailUpdatedAt").isNull()).isTrue();

            Files.delete(file);
            Files.write(file, new byte[0]);
            assertProblem(get(owner, thumbnail), 404, "thumbnail_not_found");
            Files.write(file, new byte[1024 * 1024 + 1]);
            assertProblem(get(owner, thumbnail), 404, "thumbnail_not_found");

            var staging = Files.createDirectory(file.resolveSibling(modelId + ".png.pending"));
            Files.writeString(staging.resolve("fixture"), "stale staging that cannot be removed as a file");
            assertThat(send(owner, request(MODELS + "/" + modelId).header("X-CSRF-TOKEN", csrf(owner))
                    .DELETE().build()).statusCode()).isEqualTo(204);
            assertThat(file).doesNotExist();
            assertThat(elsewhere).exists();
        }
    }

    @Test
    void reportsUnavailableThumbnailStorageWithoutBlockingTheLibrary() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var identity = read(get(owner, ME), 200).path("id").asString();
            var modelId = read(submit(owner, MODELS, "title=Blocked+storage"), 201).path("id").asString();
            var thumbnail = MODELS + "/" + modelId + "/thumbnail";
            var root = Files.createDirectories(dataDir.resolve("thumbnails"));
            var blocked = Files.writeString(root.resolve(identity), "a file where the owner directory belongs");

            try {
                assertProblem(get(owner, thumbnail), 503, "thumbnail_storage_unavailable");
                assertProblem(send(owner, put(thumbnail, csrf(owner), png(0xff1166aa))), 503, "thumbnail_storage_unavailable");
                assertThat(read(get(owner, MODELS), 200).path("items").get(0).path("thumbnailUpdatedAt").isNull()).isTrue();
                assertThat(send(owner, request(MODELS + "/" + modelId).header("X-CSRF-TOKEN", csrf(owner))
                        .DELETE().build()).statusCode()).isEqualTo(204);
                assertThat(blocked).exists();
            } finally {
                Files.deleteIfExists(blocked);
            }
        }
    }

    @Test
    void limitsConcurrentThumbnailUploads() throws Exception {
        try (var owner = browser()) {
            signInOwner(owner);
            var modelId = read(submit(owner, MODELS, "title=Busy+thumbnail"), 201).path("id").asString();
            var thumbnail = MODELS + "/" + modelId + "/thumbnail";
            var token = csrf(owner);
            var image = png(0xff1166aa);
            try (var _ = stallUpload(owner, thumbnail, token); var _ = stallUpload(owner, thumbnail, token)) {
                var busy = send(owner, put(thumbnail, token, image));
                for (int attempt = 0; busy.statusCode() != 429 && attempt < 40; attempt++) {
                    Thread.sleep(50);
                    busy = send(owner, put(thumbnail, token, image));
                }
                assertProblem(busy, 429, "uploads_busy");
            }
            var retried = send(owner, put(thumbnail, token, image));
            for (int attempt = 0; retried.statusCode() == 429 && attempt < 40; attempt++) {
                Thread.sleep(50);
                retried = send(owner, put(thumbnail, token, image));
            }
            read(retried, 200);
        }
    }

    /** Returns once the server is blocked reading the body, so the upload slot is known to be held. */
    private Socket stallUpload(HttpClient owner, String path, String token) throws Exception {
        for (int attempt = 0; attempt < 40; attempt++) {
            var socket = openStalledUpload(owner, path, token);
            Thread.sleep(100);
            if (socket.getInputStream().available() == 0) {
                return socket;
            }
            socket.close();
        }
        throw new AssertionError("The server never held an upload slot");
    }

    private Socket openStalledUpload(HttpClient owner, String path, String token) throws IOException {
        var uri = request(path).build().uri();
        var session = ((CookieManager) owner.cookieHandler().orElseThrow()).getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow();
        var socket = new Socket(uri.getHost(), uri.getPort());
        try {
            var headers = """
                    PUT %s HTTP/1.1
                    Host: %s
                    Cookie: JSESSIONID=%s
                    X-CSRF-TOKEN: %s
                    Content-Type: image/png
                    Content-Length: 1024

                    """.formatted(uri.getPath(), uri.getRawAuthority(), session.getValue(), token);
            socket.getOutputStream().write(headers.replace("\n", "\r\n").getBytes(US_ASCII));
            socket.getOutputStream().write(1);
            socket.getOutputStream().flush();
            return socket;
        } catch (IOException | RuntimeException failure) {
            socket.close();
            throw failure;
        }
    }

    private void assertThumbnail(HttpClient client, String endpoint, int expectedPixel) throws Exception {
        var response = client.send(request(endpoint).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).contains("image/png");
        assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));
        var image = ImageIO.read(new ByteArrayInputStream(response.body()));
        assertThat(image.getRGB(0, 0)).isEqualTo(expectedPixel);
    }

    private HttpRequest put(String path, String token, byte[] png) {
        var request = request(path).header("Content-Type", "image/png");
        if (token != null) {
            request.header("X-CSRF-TOKEN", token);
        }
        return request.PUT(HttpRequest.BodyPublishers.ofByteArray(png)).build();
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

    private static byte[] png(int pixel) throws IOException {
        var image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, pixel);
        var output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", output)).isTrue();
        return output.toByteArray();
    }
}
