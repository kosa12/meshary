package io.meshary.repository;

import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.SIGN_INS;

@Repository
@RequiredArgsConstructor
public class SignInRepository {

    private final DSLContext database;

    public void insert(String tokenHash, UUID account, int generation, long expiresAt) {
        database.insertInto(SIGN_INS, SIGN_INS.TOKEN_HASH, SIGN_INS.ACCOUNT_ID, SIGN_INS.AUTH_GENERATION, SIGN_INS.EXPIRES_AT)
                .values(tokenHash, account.toString(), generation, expiresAt).execute();
    }

    /** The account and generation a live token was issued for, or null when it is unknown or expired. */
    public Issued find(String tokenHash, long now) {
        return database.select(SIGN_INS.ACCOUNT_ID, SIGN_INS.AUTH_GENERATION).from(SIGN_INS)
                .where(SIGN_INS.TOKEN_HASH.eq(tokenHash).and(SIGN_INS.EXPIRES_AT.gt(now)))
                .fetchOne(record -> new Issued(UUID.fromString(record.value1()), record.value2()));
    }

    public void delete(String tokenHash) {
        database.deleteFrom(SIGN_INS).where(SIGN_INS.TOKEN_HASH.eq(tokenHash)).execute();
    }

    public int deleteExpired(long now) {
        return database.deleteFrom(SIGN_INS).where(SIGN_INS.EXPIRES_AT.le(now)).execute();
    }

    public record Issued(UUID account, int generation) {}
}
