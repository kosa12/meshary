package io.printory.model;

import java.util.UUID;

public record CurrentUser(UUID id, String username, AccountRole role) {}
