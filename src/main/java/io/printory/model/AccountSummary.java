package io.printory.model;

import java.util.UUID;

public record AccountSummary(UUID id, String username, AccountRole role, boolean enabled) {}
