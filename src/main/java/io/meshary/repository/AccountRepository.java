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
import org.jooq.Field;
import org.jooq.Records;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.ACCOUNTS;
import static io.meshary.database.generated.Tables.BLOBS;
import static io.meshary.database.generated.Tables.REVISION_FILES;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.sum;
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
        return findPrincipal(ACCOUNTS.USERNAME.eq(username));
    }

    public Optional<AccountPrincipal> findPrincipal(UUID id) {
        return findPrincipal(ACCOUNTS.ID.eq(id.toString()));
    }

    private Optional<AccountPrincipal> findPrincipal(Condition account) {
        return database.select(ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.PASSWORD_HASH, ACCOUNTS.ROLE,
                        ACCOUNTS.ENABLED, ACCOUNTS.AUTH_GENERATION)
                .from(ACCOUNTS).where(account)
                .fetchOptional(Records.mapping((id, name, hash, role, enabled, generation) ->
                        new AccountPrincipal(UUID.fromString(id), name, hash, AccountRole.valueOf(role), enabled == 1,
                                generation)));
    }

    public boolean activeGenerationExists(UUID id, int generation) {
        return database.fetchExists(selectOne().from(ACCOUNTS).where(activeGeneration(id, generation)));
    }

    public List<AccountSummary> list() {
        return database.select(ACCOUNTS.ID, ACCOUNTS.USERNAME, ACCOUNTS.ROLE, ACCOUNTS.ENABLED, usedBytes(ACCOUNTS.ID), ACCOUNTS.QUOTA_BYTES)
                .from(ACCOUNTS).orderBy(ACCOUNTS.USERNAME)
                .fetch(Records.mapping((id, username, role, enabled, used, quota) ->
                        new AccountSummary(UUID.fromString(id), username, AccountRole.valueOf(role), enabled == 1, used, quota)));
    }

    /** Bytes of the distinct stored files that the owner's drafts and revisions refer to. */
    public long usedBytes(UUID owner) {
        return database.select(usedBytes(val(owner.toString()))).fetchSingle().value1();
    }

    public Optional<Long> findQuota(UUID owner) {
        return database.select(ACCOUNTS.QUOTA_BYTES).from(ACCOUNTS).where(ACCOUNTS.ID.eq(owner.toString()))
                .fetchOptional().map(record -> record.value1());
    }

    public boolean isReferenced(UUID owner, UUID blob) {
        return database.fetchExists(selectOne().from(REVISION_FILES)
                .where(REVISION_FILES.OWNER_ID.eq(owner.toString()).and(REVISION_FILES.BLOB_ID.eq(blob.toString()))));
    }

    public static final String DEFAULT_MESH_COLOR = "fbfcfb";

    public Optional<String> findMeshColor(UUID id) {
        return database.select(ACCOUNTS.MESH_COLOR).from(ACCOUNTS).where(ACCOUNTS.ID.eq(id.toString()))
                .fetchOptional(Records.mapping(color -> color));
    }

    public boolean setMeshColor(UUID id, String color) {
        return database.update(ACCOUNTS).set(ACCOUNTS.MESH_COLOR, color).where(ACCOUNTS.ID.eq(id.toString())).execute() == 1;
    }

    public boolean setQuota(UUID id, Long quotaBytes) {
        return database.update(ACCOUNTS).set(ACCOUNTS.QUOTA_BYTES, quotaBytes).where(ACCOUNTS.ID.eq(id.toString())).execute() == 1;
    }

    private static Field<Long> usedBytes(Field<String> owner) {
        return coalesce(field(select(sum(BLOBS.SIZE_BYTES).cast(Long.class)).from(BLOBS)
                .where(BLOBS.OWNER_ID.eq(owner).and(BLOBS.ID.in(
                        select(REVISION_FILES.BLOB_ID).from(REVISION_FILES).where(REVISION_FILES.OWNER_ID.eq(owner)))))), 0L);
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

    /** Replaces a stored hash with a stronger hash of the same password, only if it is still the hash that was checked. Sessions stay valid. */
    public boolean rehash(UUID id, String currentHash, String newHash) {
        return database.update(ACCOUNTS).set(ACCOUNTS.PASSWORD_HASH, newHash)
                .where(ACCOUNTS.ID.eq(id.toString()).and(ACCOUNTS.PASSWORD_HASH.eq(currentHash))).execute() == 1;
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
