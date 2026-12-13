package io.meshary.model;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record LibraryModel(UUID id, String title, String description, String author, String sourceUrl, String license,
                           long createdAt, long updatedAt, UUID draftId, @Nullable Long thumbnailUpdatedAt,
                           List<LabelRef> collections, List<LabelRef> tags, boolean favorite,
                           @Nullable Integer revision, @Nullable UUID draftBaseId) {

    public LibraryModel withThumbnail(long version) {
        return new LibraryModel(id, title, description, author, sourceUrl, license, createdAt, updatedAt, draftId, version,
                collections, tags, favorite, revision, draftBaseId);
    }

    public LibraryModel withLabels(List<LabelRef> collections, List<LabelRef> tags) {
        return new LibraryModel(id, title, description, author, sourceUrl, license, createdAt, updatedAt, draftId,
                thumbnailUpdatedAt, collections, tags, favorite, revision, draftBaseId);
    }

    public LibraryModel withFavorite(boolean value) {
        return new LibraryModel(id, title, description, author, sourceUrl, license, createdAt, updatedAt, draftId,
                thumbnailUpdatedAt, collections, tags, value, revision, draftBaseId);
    }
}
