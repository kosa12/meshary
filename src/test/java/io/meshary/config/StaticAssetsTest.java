package io.meshary.config;

import io.meshary.HttpIntegrationTest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StaticAssetsTest extends HttpIntegrationTest {

    private static String asset(String suffix) throws Exception {
        try (var files = Files.list(Path.of("target/classes/static/assets"))) {
            return "/assets/" + files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(suffix)).findFirst().orElseThrow();
        }
    }

    @Test
    void hashedAssetsAreCachedForAYearAndCompressedButThePageAndTheApiAreNot() throws Exception {
        try (var browser = browser()) {
            var wasm = browser.send(request(asset(".wasm")).header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(wasm.statusCode()).isEqualTo(200);
            assertThat(wasm.headers().firstValue("Cache-Control")).hasValue("max-age=31536000, public, immutable");
            assertThat(wasm.headers().firstValue("Content-Encoding")).hasValue("gzip");
            assertThat(wasm.body().length).isLessThan((int) Files.size(Path.of("target/classes/static" + asset(".wasm"))) / 2);

            var script = browser.send(request(asset(".js")).header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.discarding());
            assertThat(script.headers().firstValue("Cache-Control")).hasValue("max-age=31536000, public, immutable");
            assertThat(script.headers().firstValue("Content-Encoding")).hasValue("gzip");

            var page = browser.send(request("/").header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.discarding());
            assertThat(page.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");

            var csrf = browser.send(request("/api/v1/auth/csrf").header("Accept-Encoding", "gzip").build(), HttpResponse.BodyHandlers.discarding());
            assertThat(csrf.headers().firstValue("Content-Encoding")).isEmpty();
            assertThat(csrf.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");

            var missing = browser.send(request("/assets/missing-file.js").build(), HttpResponse.BodyHandlers.discarding());
            assertThat(missing.statusCode()).isEqualTo(404);
        }
    }
}
