package io.printory.model;

import java.io.Serial;
import java.util.UUID;

import lombok.Getter;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;

@Getter
public final class AccountPrincipal extends User {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID id;
    private final AccountRole role;
    private final int authGeneration;

    public AccountPrincipal(UUID id, String username, String passwordHash, AccountRole role, boolean enabled,
            int authGeneration) {
        super(username, passwordHash, enabled, true, true, true, AuthorityUtils.createAuthorityList("ROLE_" + role.name()));
        this.id = id;
        this.role = role;
        this.authGeneration = authGeneration;
    }
}
