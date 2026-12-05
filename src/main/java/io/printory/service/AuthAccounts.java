package io.printory.service;

import io.printory.model.AccountPrincipal;
import io.printory.model.AccountRole;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jspecify.annotations.NonNull;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Service
@RequiredArgsConstructor
public class AuthAccounts implements UserDetailsService {

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9_.-]{2,31}", Pattern.CASE_INSENSITIVE);
    private static final int BCRYPT_MAX_BYTES = 72;

    private final DSLContext database;
    private final PasswordEncoder passwords;

    public boolean setupRequired() {
        return !database.fetchExists(selectOne().from(ACCOUNTS));
    }

    public boolean createFirstAdministrator(String username, String password) {
        return database.insertInto(ACCOUNTS, ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE)
                .select(database.select(val(UUID.randomUUID().toString()), val(normalizeUsername(username)),
                                val(passwords.encode(password)), val(AccountRole.ADMIN.name()))
                        .where(notExists(selectOne().from(ACCOUNTS))))
                .execute() == 1;
    }

    @Override
    public UserDetails loadUserByUsername(@NonNull String username) {
        return database.select(ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE,
                        ACCOUNTS.ENABLED, ACCOUNTS.AUTH_GENERATION)
                .from(ACCOUNTS).where(ACCOUNTS.USERNAME.eq(normalizeUsername(username)))
                .fetchOptional().map(account -> new AccountPrincipal(UUID.fromString(account.value1()), account.value2(),
                        account.value3(), AccountRole.valueOf(account.value4()), account.value5() == 1, account.value6()))
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    public boolean sessionIsCurrent(AccountPrincipal principal) {
        return database.fetchExists(selectOne().from(ACCOUNTS).where(ACCOUNTS.ID.eq(principal.getId().toString())
                .and(ACCOUNTS.ENABLED.eq(1)).and(ACCOUNTS.AUTH_GENERATION.eq(principal.getAuthGeneration()))));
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
