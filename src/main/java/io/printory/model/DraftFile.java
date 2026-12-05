package io.printory.model;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record DraftFile(UUID id, String path, String kind, long sizeBytes, long createdAt, String format, String sha256,
                        @Nullable FileMetadata metadata) {

    public DraftFile withMetadata(@Nullable FileMetadata value) {
        return new DraftFile(id, path, kind, sizeBytes, createdAt, format, sha256, value);
    }
}
