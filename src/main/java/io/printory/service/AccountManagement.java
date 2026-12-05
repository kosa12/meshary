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
import io.printory.model.Ids;
import io.printory.model.AccountPrincipal;
import io.printory.model.AccountRole;
import io.printory.model.AccountSummary;
import io.printory.repository.AccountRepository;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import static io.printory.service.AuthAccounts.normalizeUsername;
import static io.printory.service.AuthAccounts.validLoginPassword;
import static io.printory.service.AuthAccounts.validSetupPassword;
import static io.printory.service.AuthAccounts.validUsername;

@Service
@RequiredArgsConstructor
public class AccountManagement {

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
        return new AccountSummary(id, name, role, true);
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
        }
    }

    public void resetPassword(AccountPrincipal actor, UUID accountId, String password) {
        if (actor.getId().equals(accountId)) {
            throw new ForbiddenOperationException();
        }
        if (!accounts.resetPassword(accountId, encodeNewPassword(password))) {
            throw new AccountNotFoundException();
        }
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
    }

    private String encodeNewPassword(String password) {
        if (!validSetupPassword(password)) {
            throw new InvalidNewPasswordException();
        }
        return passwords.encode(password);
    }
}
