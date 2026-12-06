package io.meshary.model;

import io.meshary.exception.InvalidFileMetadataException;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

public record FileMetadataReport(@Nullable String status, @Nullable Integer parserVersion, @Nullable List<Double> dimensions,
                                 @Nullable String unit, @Nullable Integer triangles, @Nullable Integer objects,
                                 @Nullable String error) {

    static final int MAX_TRIANGLES = 2_000_000;
    private static final double MAX_DIMENSION = 1e9;

    /** The parser is derived from the stored filename, never from the request. */
    public static String parserFor(String path) {
        var parser = parserFor(path, true);
        return parser;
    }

    public static @Nullable String parserFor(String path, boolean required) {
        var extension = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return switch (extension) {
            case "stl", "obj", "3mf" -> extension;
            case "step", "stp" -> "step";
            default -> {
                if (required) {
                    throw new InvalidFileMetadataException("Geometry details are only available for STL, OBJ, 3MF and STEP files.");
                }
                yield null;
            }
        };
    }

    public FileMetadata validate(String parser, long now) {
        if (parserVersion == null || parserVersion < 1 || parserVersion > 1000) {
            throw invalid("Send a parser version between 1 and 1000.");
        }
        if ("FAILED".equals(status)) {
            if (error == null || error.isBlank() || error.length() > 200 || error.codePoints().anyMatch(Character::isISOControl)) {
                throw invalid("A failed extraction needs a short single-line reason.");
            }
            if (dimensions != null || unit != null || triangles != null || objects != null) {
                throw invalid("A failed extraction cannot include measurements.");
            }
            return new FileMetadata("FAILED", parserVersion, null, null, null, null, error.strip(), now);
        }
        if (!"SUCCEEDED".equals(status) || error != null) {
            throw invalid("Use the status SUCCEEDED or FAILED, and no error text for SUCCEEDED.");
        }
        if (dimensions == null || dimensions.size() != 3 || dimensions.stream().anyMatch(
                value -> value == null || !Double.isFinite(value) || value < 0 || value > MAX_DIMENSION)) {
            throw invalid("Send three finite, non-negative dimensions.");
        }
        if (triangles == null || triangles < 1 || triangles > MAX_TRIANGLES) {
            throw invalid("The triangle count must be between 1 and " + MAX_TRIANGLES + ".");
        }
        var metric = parser.equals("3mf") || parser.equals("step");
        if (metric ? !"mm".equals(unit) : unit != null) {
            throw invalid(metric ? "This format reports millimeters." : "This format has no physical unit.");
        }
        if (parser.equals("3mf") ? objects == null || objects < 0 || objects > 100_000 : objects != null) {
            throw invalid("Only 3MF files report an object count.");
        }
        return new FileMetadata("SUCCEEDED", parserVersion, List.copyOf(dimensions), unit, triangles, objects, null, now);
    }

    private static InvalidFileMetadataException invalid(String detail) {
        return new InvalidFileMetadataException(detail);
    }
}
