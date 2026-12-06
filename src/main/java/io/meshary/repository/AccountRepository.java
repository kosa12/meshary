package io.meshary.repository;

import io.meshary.model.AccountPrincipal;
import io.meshary.model.AccountRole;
import io.meshary.model.AccountSummary;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.ACCOUNTS;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Repository
@RequiredArgsConstructor
public class AccountRepository {

    private final DSLContext database;

    public boolean anyAccounts() {
        return database.fetchExists(selectOne().from(ACCOUNTS));
    }

    public boolean existsById(UUID id) {
        return database.fetchExists(selectOne().from(ACCOUNTS).where(ACCOUNTS.ID.eq(id.toString())));
    }

    public boolean insertFirstAdministrator(UUID id, String username, String passwordHash) {
        return database.insertInto(ACCOUNTS, ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE)
                .select(database.select(val(id.toString()), val(username), val(passwordHash), val(AccountRole.ADMIN.name()))
                        .where(notExists(selectOne().from(ACCOUNTS))))
                .execute() == 1;
    }

    public boolean insert(UUID id, String username, String passwordHash, AccountRole role) {
        return database.insertInto(ACCOUNTS, ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE)
                .values(id.toString(), username, passwordHash, role.name())
                .onConflict(ACCOUNTS.USERNAME).doNothing().execute() == 1;
    }

    public Optional<AccountPrincipal> findPrincipal(String username) {
        return database.select(ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE,
                        ACCOUNTS.ENABLED, ACCOUNTS.AUTH_GENERATION)
                .from(ACCOUNTS).where(ACCOUNTS.USERNAME.eq(username))
                .fetchOptional(Records.mapping((id, name, hash, role, enabled, generation) ->
                        new AccountPrincipal(UUID.fromString(id), name, hash, AccountRole.valueOf(role), enabled == 1,
                                generation)));
    }

    public boolean activeGenerationExists(UUID id, int generation) {
        return database.fetchExists(selectOne().from(ACCOUNTS).where(activeGeneration(id, generation)));
    }

    public List<AccountSummary> list() {
        return database.select(ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.ROLE, ACCOUNTS.ENABLED)
                .from(ACCOUNTS).orderBy(ACCOUNTS.USERNAME)
                .fetch(Records.mapping((id, username, role, enabled) ->
                        new AccountSummary(UUID.fromString(id), username, AccountRole.valueOf(role), enabled == 1)));
    }

    public boolean updateEnabled(UUID accountId, boolean enabled) {
        var id = accountId.toString();
        int target = enabled ? 1 : 0;
        var other = ACCOUNTS.as("other_admin");
        var canDisable = ACCOUNTS.ROLE.ne(AccountRole.ADMIN.name()).or(exists(selectOne().from(other)
                .where(other.ID.ne(id).and(other.ROLE.eq(AccountRole.ADMIN.name())).and(other.ENABLED.eq(1)))));

        return database.update(ACCOUNTS).set(ACCOUNTS.ENABLED, target)
                .set(ACCOUNTS.AUTH_GENERATION, ACCOUNTS.AUTH_GENERATION.add(1))
                .where(ACCOUNTS.ID.eq(id).and(ACCOUNTS.ENABLED.ne(target)).and(enabled ? noCondition() : canDisable))
                .execute() == 1;
    }

    public Optional<Boolean> findEnabled(UUID id) {
        return database.select(ACCOUNTS.ENABLED).from(ACCOUNTS).where(ACCOUNTS.ID.eq(id.toString()))
                .fetchOptional(record -> record.value1() == 1);
    }

    public Optional<String> findActivePasswordHash(UUID id, int generation) {
        return database.select(ACCOUNTS.PASSWORD_HASH).from(ACCOUNTS).where(activeGeneration(id, generation))
                .fetchOptional(ACCOUNTS.PASSWORD_HASH);
    }

    /** Returns false when the account does not exist; throws when another account already uses the name. */
    public boolean rename(UUID id, String username) {
        return database.update(ACCOUNTS).set(ACCOUNTS.USERNAME, username).where(ACCOUNTS.ID.eq(id.toString()))
                .execute() == 1;
    }

    public Optional<String> findUsername(UUID id) {
        return database.select(ACCOUNTS.USERNAME).from(ACCOUNTS).where(ACCOUNTS.ID.eq(id.toString()))
                .fetchOptional(ACCOUNTS.USERNAME);
    }

    public boolean resetPassword(UUID id, String passwordHash) {
        return updatePassword(ACCOUNTS.ID.eq(id.toString()), passwordHash);
    }

    public boolean changeActivePassword(UUID id, int generation, String passwordHash) {
        return updatePassword(activeGeneration(id, generation), passwordHash);
    }

    private boolean updatePassword(Condition account, String passwordHash) {
        return database.update(ACCOUNTS).set(ACCOUNTS.PASSWORD_HASH, passwordHash)
                .set(ACCOUNTS.AUTH_GENERATION, ACCOUNTS.AUTH_GENERATION.add(1))
                .where(account).execute() == 1;
    }

    private static Condition activeGeneration(UUID id, int generation) {
        return ACCOUNTS.ID.eq(id.toString()).and(ACCOUNTS.ENABLED.eq(1))
                .and(ACCOUNTS.AUTH_GENERATION.eq(generation));
    }
}
