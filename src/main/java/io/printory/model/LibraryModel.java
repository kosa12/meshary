package io.printory.model;

import java.util.UUID;

public record LibraryModel(UUID id, String title, String description, String author, String sourceUrl, String license,
                           long createdAt, long updatedAt, UUID draftId) {}
