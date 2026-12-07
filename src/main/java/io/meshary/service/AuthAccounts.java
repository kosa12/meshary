package io.meshary.service;

import io.meshary.model.Ids;
import io.meshary.model.AccountPrincipal;
import io.meshary.repository.AccountRepository;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthAccounts implements UserDetailsService, UserDetailsPasswordService {

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9_.-]{2,31}", Pattern.CASE_INSENSITIVE);
    private static final int BCRYPT_MAX_BYTES = 72;

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;

    public boolean setupRequired() {
        return !accounts.anyAccounts();
    }

    public boolean createFirstAdministrator(String username, String password) {
        return accounts.insertFirstAdministrator(Ids.next(), normalizeUsername(username), passwords.encode(password));
    }

    @Override
    public UserDetails loadUserByUsername(@NonNull String username) {
        return accounts.findPrincipal(normalizeUsername(username))
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    /** Called by Spring Security after a successful sign-in when the stored hash is weaker than the current setting; {@code newHash} is already encoded. */
    @Override
    public UserDetails updatePassword(@NonNull UserDetails user, String newHash) {
        if (user instanceof AccountPrincipal principal) {
            try {
                accounts.rehash(principal.getId(), principal.getPassword(), newHash);
                log.info("Password hash upgraded at sign-in: account={}", principal.getId());
            } catch (RuntimeException failure) {
                // The sign-in itself succeeded; the hash is upgraded at the next one.
                log.warn("Password hash could not be upgraded: account={}", principal.getId());
            }
        }
        return user;
    }

    /** The stored name: a session keeps the name it signed in with, which goes stale after a rename. */
    public String currentUsername(AccountPrincipal principal) {
        return accounts.findUsername(principal.getId()).orElse(principal.getUsername());
    }

    public String meshColor(UUID id) {
        return "#" + accounts.findMeshColor(id).orElse(AccountRepository.DEFAULT_MESH_COLOR);
    }

    public boolean sessionIsCurrent(AccountPrincipal principal) {
        return accounts.activeGenerationExists(principal.getId(), principal.getAuthGeneration());
    }

    public static boolean validUsername(String username) {
        return username != null && username.length() <= 32 && USERNAME.matcher(username.trim()).matches();
    }

    public static boolean validLoginPassword(String password) {
        return password != null && !password.isEmpty() && password.length() <= BCRYPT_MAX_BYTES
                && password.indexOf('\0') < 0
                && password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }

    public static boolean validSetupPassword(String password) {
        return validLoginPassword(password) && password.codePointCount(0, password.length()) >= 12;
    }

    public static String normalizeUsername(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
