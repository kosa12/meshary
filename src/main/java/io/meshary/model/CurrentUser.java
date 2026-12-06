package io.meshary.model;

import java.util.UUID;

public record CurrentUser(UUID id, String username, AccountRole role, String meshColor) {}
