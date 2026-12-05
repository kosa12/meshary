package io.printory.model;

import io.printory.exception.InvalidUploadException;
import io.printory.exception.UnsupportedFileTypeException;
import java.util.Locale;

import org.jspecify.annotations.NonNull;
import org.springframework.web.util.UriUtils;

import static java.nio.charset.StandardCharsets.UTF_8;

public record UploadPath(String path, String kind) {

    public static UploadPath parse(String encoded) {
        if (encoded == null || encoded.length() > 3072) {
            throw invalidPath();
        }

        String path;
        try {
            path = UriUtils.decode(encoded, UTF_8);
        } catch (IllegalArgumentException failure) {
            throw invalidPath();
        }

        if (path.getBytes(UTF_8).length > 1024 || path.codePoints().anyMatch(UploadPath::invalidCharacter)) {
            throw invalidPath();
        }

        var segments = path.split("/", -1);
        for (var segment : segments) {
            if (segment.isBlank() || !segment.equals(segment.strip()) || segment.endsWith(".")
                    || segment.getBytes(UTF_8).length > 255) {
                throw invalidPath();
            }
        }

        var kind = getKind(segments);
        return new UploadPath(path, kind);
    }

    private static @NonNull String getKind(String[] segments) {
        var name = segments[segments.length - 1];
        var extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);

        if (name.lastIndexOf('.') < 1) {
            throw new UnsupportedFileTypeException();
        }

        return switch (extension) {
            case "stl", "obj" -> "MESH";
            case "step", "stp" -> "CAD";
            case "3mf" -> "PROJECT";
            case "pdf", "txt", "md" -> "DOCUMENT";
            case "png", "jpg", "jpeg", "webp" -> "IMAGE";
            default -> throw new UnsupportedFileTypeException();
        };
    }

    private static boolean invalidCharacter(int character) {
        return Character.isISOControl(character) || Character.getType(character) == Character.FORMAT
                || "\\:\"<>|?*".indexOf(character) >= 0;
    }

    private static InvalidUploadException invalidPath() {
        return new InvalidUploadException("Use a valid relative file path with a supported filename.");
    }
}
