package io.printory.model;

import java.util.UUID;

public record LabelSummary(UUID id, String name, int modelCount, long createdAt, long updatedAt) {}
