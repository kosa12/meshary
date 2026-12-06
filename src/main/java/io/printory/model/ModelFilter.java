package io.printory.model;

import io.printory.exception.InvalidFilterException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Validated library list options. {@code match} is a prepared FTS5 query, empty when the text has no words. */
public record ModelFilter(@Nullable String match, @Nullable UUID collection, @Nullable UUID tag, @Nullable List<String> extensions,
                          boolean favorite, Sort sort) {

    public enum Sort { UPDATED, CREATED, TITLE, RELEVANCE }

    public static ModelFilter parse(String text, String collection, String tag, String format, boolean favorite, String sort) {
        var match = SearchQuery.parse(text);
        var chosen = sort == null || sort.isBlank() ? (match == null ? Sort.UPDATED : Sort.RELEVANCE) : sort(sort);
        if (chosen == Sort.RELEVANCE && match == null) {
            throw new InvalidFilterException("Sorting by relevance needs search text.");
        }
        return new ModelFilter(match, id(collection, "collection"), id(tag, "tag"), extensions(format), favorite, chosen);
    }

    private static Sort sort(String value) {
        try {
            return Sort.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidFilterException("Sort by updated, created, title or relevance.");
        }
    }

    private static UUID id(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidFilterException("The " + name + " filter must be an identifier.");
        }
    }

    private static List<String> extensions(String format) {
        if (format == null || format.isBlank()) {
            return null;
        }
        return switch (format.toLowerCase(Locale.ROOT)) {
            case "stl" -> List.of("stl");
            case "obj" -> List.of("obj");
            case "3mf" -> List.of("3mf");
            case "step" -> List.of("step", "stp");
            default -> throw new InvalidFilterException("Filter by format stl, obj, 3mf or step.");
        };
    }
}
