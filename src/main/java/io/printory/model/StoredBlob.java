package io.printory.model;

import java.util.UUID;

public record StoredBlob(UUID id, String sha256, long sizeBytes) {}
