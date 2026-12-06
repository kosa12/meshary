package io.meshary.model;

import io.meshary.exception.InvalidUploadException;
import io.meshary.exception.UnsupportedFileTypeException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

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

    /** Every file extension Meshary can store, with its kind, in display order. */
    public static final Map<String, String> EXTENSIONS = extensions();

    private static Map<String, String> extensions() {
        var map = new LinkedHashMap<String, String>();
        for (var extension : new String[] {"stl", "obj"}) {
            map.put(extension, "MESH");
        }
        map.put("step", "CAD");
        map.put("stp", "CAD");
        map.put("3mf", "PROJECT");
        for (var extension : new String[] {"pdf", "txt", "md"}) {
            map.put(extension, "DOCUMENT");
        }
        for (var extension : new String[] {"png", "jpg", "jpeg", "webp"}) {
            map.put(extension, "IMAGE");
        }
        return Collections.unmodifiableMap(map);
    }

    public String extension() {
        return path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static @NonNull String getKind(String[] segments) {
        var name = segments[segments.length - 1];
        var extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);

        var kind = name.lastIndexOf('.') < 1 ? null : EXTENSIONS.get(extension);
        if (kind == null) {
            throw new UnsupportedFileTypeException();
        }
        return kind;
    }

    private static boolean invalidCharacter(int character) {
        return Character.isISOControl(character) || Character.getType(character) == Character.FORMAT
                || "\\:\"<>|?*".indexOf(character) >= 0;
    }

    private static InvalidUploadException invalidPath() {
        return new InvalidUploadException("Use a valid relative file path with a supported filename.");
    }
}
