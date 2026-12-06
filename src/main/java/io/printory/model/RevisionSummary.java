package io.printory.model;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record RevisionSummary(UUID id, int sequence, @Nullable String changelog, long publishedAt, int fileCount,
                              boolean current) {}
