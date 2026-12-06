package io.printory.model;

import java.util.Locale;

public enum LabelKind {
    COLLECTION("collections"),
    TAG("tags");

    private final String path;

    LabelKind(String path) {
        this.path = path;
    }

    /** Maps the URL segment; the controller only routes the two known segments here. */
    public static LabelKind fromPath(String path) {
        return path.toLowerCase(Locale.ROOT).equals(TAG.path) ? TAG : COLLECTION;
    }

    public String singular() {
        return this == TAG ? "tag" : "collection";
    }
}
