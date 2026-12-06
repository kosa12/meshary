package io.meshary.model;

import java.util.List;

/** {@code maxFileBytes} is the effective limit; {@code ceilingBytes} is what the deployment allows at most. */
public record UploadSettings(long maxFileBytes, long ceilingBytes, boolean custom, List<Format> formats) {

    public record Format(String extension, String kind, boolean permitted) {}
}
