package io.printory.model;

import java.util.UUID;

public record DraftFile(UUID id, String path, String kind, long sizeBytes, long createdAt, String format, String sha256) {}
