package io.meshary.model;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

public record AccountSummary(UUID id, String username, AccountRole role, boolean enabled, long usedBytes,
                             @Nullable Long quotaBytes) {}
