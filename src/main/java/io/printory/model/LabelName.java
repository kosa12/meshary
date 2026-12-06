package io.printory.model;

import io.printory.exception.InvalidLabelNameException;
import java.text.Normalizer;
import java.util.Locale;

/** A display name plus the key used to detect duplicates (NFKC, case-folded, single spaces). */
public record LabelName(String display, String key) {

    static final int MAX_LENGTH = 50;

    public static LabelName parse(String input, LabelKind kind) {
        // \p{Z} covers non-breaking and ideographic spaces, which \s and strip() leave alone.
        var display = input == null ? "" : input.replaceAll("[\\s\\p{Z}]+", " ").strip();
        if (display.isEmpty() || display.codePointCount(0, display.length()) > MAX_LENGTH
                || display.codePoints().anyMatch(point -> Character.isISOControl(point)
                || Character.getType(point) == Character.FORMAT || Character.getType(point) == Character.SURROGATE)) {
            throw new InvalidLabelNameException("Enter a " + kind.singular() + " name of 1 to " + MAX_LENGTH
                    + " characters without control characters.");
        }
        return new LabelName(display, Normalizer.normalize(display, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT));
    }
}
