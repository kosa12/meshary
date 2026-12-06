package io.meshary.model;

import org.jspecify.annotations.Nullable;

/** {@code usedBytes} counts each distinct stored file the account's models refer to once; null quota means no limit. */
public record StorageUsage(long usedBytes, @Nullable Long quotaBytes) {}
