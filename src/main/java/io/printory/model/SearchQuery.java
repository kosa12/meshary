package io.printory.model;

import io.printory.exception.InvalidSearchException;
import java.util.regex.Pattern;

/**
 * Turns free text into a constrained FTS5 query: only letter and digit words survive, each quoted as a prefix term,
 * so user input can never reach FTS5 operators, column filters or NEAR syntax.
 */
public final class SearchQuery {

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final int MAX_TEXT = 200;
    private static final int MAX_TERMS = 10;
    private static final int MAX_WORD = 64;

    private SearchQuery() {}

    /** Returns null for blank text (no search) and an empty string when the text holds no searchable words. */
    public static String parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        if (text.length() > MAX_TEXT) {
            throw new InvalidSearchException();
        }
        var terms = new StringBuilder();
        var matcher = WORD.matcher(text);
        for (int count = 0; count < MAX_TERMS && matcher.find(); count++) {
            var word = matcher.group();
            terms.append(terms.isEmpty() ? "" : " ").append('"')
                    .append(word, 0, Math.min(word.length(), MAX_WORD)).append("\"*");
        }
        return terms.toString();
    }
}
