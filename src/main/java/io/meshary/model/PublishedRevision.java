package io.meshary.model;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record PublishedRevision(UUID id, int sequence, @Nullable String changelog, long publishedAt, int fileCount) {}
