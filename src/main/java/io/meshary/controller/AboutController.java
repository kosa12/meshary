package io.meshary.controller;

import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class AboutController {

    private final ObjectProvider<BuildProperties> build;

    /** Open to every signed-in account; it says nothing about the library. */
    @GetMapping("/api/v1/about")
    Map<String, String> about() {
        var properties = build.getIfAvailable();
        var version = properties == null ? null : properties.getVersion();
        return Map.of("version", version == null ? "development" : version);
    }
}
