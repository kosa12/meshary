package io.printory.service;

import io.printory.exception.AccountNotFoundException;
import io.printory.exception.AuthenticationRequiredException;
import io.printory.exception.ForbiddenOperationException;
import io.printory.exception.InvalidAccountDetailsException;
import io.printory.exception.InvalidCredentialsException;
import io.printory.exception.InvalidNewPasswordException;
import io.printory.exception.LastAdministratorException;
import io.printory.exception.SelfDisableException;
import io.printory.exception.UsernameTakenException;
import io.printory.model.AccountPrincipal;
import io.printory.model.AccountRole;
import io.printory.model.AccountSummary;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static io.printory.service.AuthAccounts.normalizeUsername;
import static io.printory.service.AuthAccounts.validLoginPassword;
import static io.printory.service.AuthAccounts.validSetupPassword;
import static io.printory.service.AuthAccounts.validUsername;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.selectOne;

@Service
@RequiredArgsConstructor
public class AccountManagement {

    private final DSLContext database;
    private final PasswordEncoder passwords;

    public List<AccountSummary> list() {
        return database.select(ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.ROLE, ACCOUNTS.ENABLED)
                .from(ACCOUNTS).orderBy(ACCOUNTS.USERNAME)
                .fetch(Records.mapping((id, username, role, enabled) ->
                        new AccountSummary(UUID.fromString(id), username, AccountRole.valueOf(role), enabled == 1)));
    }

    public AccountSummary create(String username, String password, AccountRole role) {
        if (!validUsername(username)) {
            throw new InvalidAccountDetailsException();
        }
        var id = UUID.randomUUID();
        var name = normalizeUsername(username);
        int created = database.insertInto(ACCOUNTS, ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE)
                .values(id.toString(), name, encodeNewPassword(password), role.name())
                .onConflict(ACCOUNTS.USERNAME).doNothing().execute();
        if (created == 0) {
            throw new UsernameTakenException();
        }
        return new AccountSummary(id, name, role, true);
    }

    public void setEnabled(AccountPrincipal actor, UUID accountId, boolean enabled) {
        if (!enabled && actor.getId().equals(accountId)) {
            throw new SelfDisableException();
        }
        var id = accountId.toString();
        int target = enabled ? 1 : 0;
        var other = ACCOUNTS.as("other_admin");
        var canDisable = ACCOUNTS.ROLE.ne(AccountRole.ADMIN.name()).or(exists(selectOne().from(other)
                .where(other.ID.ne(id).and(other.ROLE.eq(AccountRole.ADMIN.name())).and(other.ENABLED.eq(1)))));
        int changed = database.update(ACCOUNTS).set(ACCOUNTS.ENABLED, target)
                .set(ACCOUNTS.AUTH_GENERATION, ACCOUNTS.AUTH_GENERATION.add(1))
                .where(ACCOUNTS.ID.eq(id).and(ACCOUNTS.ENABLED.ne(target)).and(enabled ? noCondition() : canDisable))
                .execute();
        if (changed == 0) {
            var current = database.select(ACCOUNTS.ENABLED).from(ACCOUNTS).where(ACCOUNTS.ID.eq(id))
                    .fetchOptional().orElseThrow(AccountNotFoundException::new);
            if (current.value1() != target) {
                throw new LastAdministratorException();
            }
        }
    }

    public void resetPassword(AccountPrincipal actor, UUID accountId, String password) {
        if (actor.getId().equals(accountId)) {
            throw new ForbiddenOperationException();
        }
        int changed = database.update(ACCOUNTS).set(ACCOUNTS.PASSWORD_HASH, encodeNewPassword(password))
                .set(ACCOUNTS.AUTH_GENERATION, ACCOUNTS.AUTH_GENERATION.add(1))
                .where(ACCOUNTS.ID.eq(accountId.toString())).execute();
        if (changed == 0) {
            throw new AccountNotFoundException();
        }
    }

    public void changePassword(AccountPrincipal principal, String currentPassword, String newPassword) {
        var current = ACCOUNTS.ID.eq(principal.getId().toString()).and(ACCOUNTS.ENABLED.eq(1))
                .and(ACCOUNTS.AUTH_GENERATION.eq(principal.getAuthGeneration()));
        var hash = database.select(ACCOUNTS.PASSWORD_HASH).from(ACCOUNTS).where(current)
                .fetchOptional().orElseThrow(AuthenticationRequiredException::new).value1();
        if (!validLoginPassword(currentPassword) || !passwords.matches(currentPassword, hash)) {
            throw new InvalidCredentialsException();
        }
        int changed = database.update(ACCOUNTS).set(ACCOUNTS.PASSWORD_HASH, encodeNewPassword(newPassword))
                .set(ACCOUNTS.AUTH_GENERATION, ACCOUNTS.AUTH_GENERATION.add(1))
                .where(current).execute();
        if (changed == 0) {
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
