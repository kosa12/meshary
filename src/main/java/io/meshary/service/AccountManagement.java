package io.meshary.service;

import io.meshary.exception.AccountNotFoundException;
import io.meshary.exception.AuthenticationRequiredException;
import io.meshary.exception.ForbiddenOperationException;
import io.meshary.exception.InvalidAccountDetailsException;
import io.meshary.exception.InvalidCredentialsException;
import io.meshary.exception.InvalidMeshColorException;
import io.meshary.exception.InvalidNewPasswordException;
import io.meshary.exception.LastAdministratorException;
import io.meshary.exception.SelfDisableException;
import io.meshary.exception.UsernameTakenException;
import io.meshary.model.Ids;
import io.meshary.model.AccountPrincipal;
import io.meshary.model.AccountRole;
import io.meshary.model.AccountSummary;
import io.meshary.model.StorageUsage;
import io.meshary.repository.AccountRepository;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.jooq.exception.IntegrityConstraintViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import static io.meshary.service.AuthAccounts.normalizeUsername;
import static io.meshary.service.AuthAccounts.validLoginPassword;
import static io.meshary.service.AuthAccounts.validSetupPassword;
import static io.meshary.service.AuthAccounts.validUsername;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccountManagement {

    private static final Pattern MESH_COLOR = Pattern.compile("#[0-9a-f]{6}");

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;

    public List<AccountSummary> list() {
        return accounts.list();
    }

    public AccountSummary create(String username, String password, AccountRole role) {
        if (!validUsername(username)) {
            throw new InvalidAccountDetailsException();
        }
        var id = Ids.next();
        var name = normalizeUsername(username);
        if (!accounts.insert(id, name, encodeNewPassword(password), role)) {
            throw new UsernameTakenException();
        }
        log.info("Account created: account={} role={}", id, role);
        return new AccountSummary(id, name, role, true, 0, null);
    }

    public void setEnabled(AccountPrincipal actor, UUID accountId, boolean enabled) {
        if (!enabled && actor.getId().equals(accountId)) {
            throw new SelfDisableException();
        }
        if (!accounts.updateEnabled(accountId, enabled)) {
            var current = accounts.findEnabled(accountId).orElseThrow(AccountNotFoundException::new);
            if (current != enabled) {
                throw new LastAdministratorException();
            }
            return;
        }
        log.info("Account {}: account={} actor={}", enabled ? "enabled" : "disabled", accountId, actor.getId());
    }

    /** A null quota removes the limit. Usage above a new quota is kept; only new uploads are refused. */
    public void setQuota(AccountPrincipal actor, UUID accountId, @Nullable Long quotaBytes) {
        if (quotaBytes != null && quotaBytes < 0) {
            throw new InvalidAccountDetailsException();
        }
        if (!accounts.setQuota(accountId, quotaBytes)) {
            throw new AccountNotFoundException();
        }
        log.info("Account quota changed: account={} quotaBytes={} actor={}", accountId, quotaBytes == null ? "none" : quotaBytes,
                actor.getId());
    }

    public StorageUsage storage(UUID accountId) {
        return new StorageUsage(accounts.usedBytes(accountId), accounts.findQuota(accountId).orElse(null));
    }

    public void rename(AccountPrincipal actor, UUID accountId, String username) {
        if (!validUsername(username)) {
            throw new InvalidAccountDetailsException();
        }
        try {
            if (!accounts.rename(accountId, normalizeUsername(username))) {
                throw new AccountNotFoundException();
            }
        } catch (IntegrityConstraintViolationException conflict) {
            throw new UsernameTakenException();
        }
        log.info("Account renamed: account={} actor={}", accountId, actor.getId());
    }

    public void resetPassword(AccountPrincipal actor, UUID accountId, String password) {
        if (actor.getId().equals(accountId)) {
            throw new ForbiddenOperationException();
        }
        if (!accounts.resetPassword(accountId, encodeNewPassword(password))) {
            throw new AccountNotFoundException();
        }
        log.info("Account password reset: account={} actor={}", accountId, actor.getId());
    }

    public void changePassword(AccountPrincipal principal, String currentPassword, String newPassword) {
        var id = principal.getId();
        var generation = principal.getAuthGeneration();
        var hash = accounts.findActivePasswordHash(id, generation).orElseThrow(AuthenticationRequiredException::new);
        if (!validLoginPassword(currentPassword) || !passwords.matches(currentPassword, hash)) {
            throw new InvalidCredentialsException();
        }
        if (!accounts.changeActivePassword(id, generation, encodeNewPassword(newPassword))) {
            throw new AuthenticationRequiredException();
        }
        log.info("Account password changed: account={}", id);
    }

    public void setMeshColor(UUID id, String color) {
        var normalized = color == null ? "" : color.trim().toLowerCase(Locale.ROOT);
        if (!MESH_COLOR.matcher(normalized).matches()) {
            throw new InvalidMeshColorException();
        }
        if (!accounts.setMeshColor(id, normalized.substring(1))) {
            throw new AuthenticationRequiredException();
        }
    }

    private String encodeNewPassword(String password) {
        if (!validSetupPassword(password)) {
            throw new InvalidNewPasswordException();
        }
        return passwords.encode(password);
    }
}
