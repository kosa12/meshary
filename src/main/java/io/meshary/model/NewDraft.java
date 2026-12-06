package io.meshary.model;

import java.util.UUID;

public record NewDraft(UUID id, UUID baseRevisionId, int fileCount) {}
