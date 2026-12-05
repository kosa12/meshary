package io.printory.model;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record LibraryModel(UUID id, String title, String description, String author, String sourceUrl, String license,
                           long createdAt, long updatedAt, UUID draftId, @Nullable Long thumbnailUpdatedAt) {

    public LibraryModel withThumbnail(long version) {
        return new LibraryModel(id, title, description, author, sourceUrl, license, createdAt, updatedAt, draftId, version);
    }
}
