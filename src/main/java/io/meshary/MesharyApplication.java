package io.meshary;

import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.NativeDetector;

@SpringBootApplication
public class MesharyApplication {

    static void main(String[] args) {
        var application = new SpringApplication(MesharyApplication.class);
        if (NativeDetector.inNativeImage()) {
            // Flyway cannot list a native image's embedded resources and says so twice per start; the migrations are
            // still found and validated (the startup log reports the schema version), so only that notice is silenced.
            application.setDefaultProperties(Map.of(
                    "logging.level.org.flywaydb.core.FlywayExecutor", "ERROR",
                    "logging.level.org.flywaydb.core.internal.scanner.classpath.ClassPathScanner", "ERROR"));
        }
        application.run(args);
    }
}
