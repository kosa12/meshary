package io.meshary.service;

import io.meshary.model.AccountPrincipal;
import io.meshary.repository.AccountRepository;
import io.meshary.repository.SignInRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Keeps people signed in across restarts and idle sessions for a fixed time after signing in (no renewal while they use it). */
@Slf4j
@Service
public class PersistentSignIns {

    public static final String COOKIE = "meshary-signin";
    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SignInRepository signIns;
    private final AccountRepository accounts;
    private final Duration ttl;

    PersistentSignIns(SignInRepository signIns, AccountRepository accounts, @Value("${meshary.session.ttl:180d}") Duration ttl) {
        this.signIns = signIns;
        this.accounts = accounts;
        this.ttl = ttl;
    }

    public Duration ttl() {
        return ttl;
    }

    /** Stores a new sign-in for the account and returns the token the browser must keep. */
    public String issue(AccountPrincipal principal) {
        var bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        signIns.insert(hash(token), principal.getId(), principal.getAuthGeneration(), System.currentTimeMillis() + ttl.toMillis());
        return token;
    }

    /** The account a token signs in, or empty when it is unknown, expired or from before a disable or password change. */
    public Optional<AccountPrincipal> restore(String token) {
        if (token == null || token.length() > 64) {
            return Optional.empty();
        }
        var hash = hash(token);
        var issued = signIns.find(hash, System.currentTimeMillis());
        var principal = issued == null ? Optional.<AccountPrincipal>empty() : accounts.findPrincipal(issued.account())
                .filter(account -> account.isEnabled() && account.getAuthGeneration() == issued.generation());
        if (principal.isEmpty()) {
            signIns.delete(hash);
        }
        return principal;
    }

    public void revoke(String token) {
        if (token != null) {
            signIns.delete(hash(token));
        }
    }

    @Scheduled(initialDelayString = "PT15M", fixedDelayString = "PT24H")
    void purgeExpired() {
        var removed = signIns.deleteExpired(System.currentTimeMillis());
        if (removed > 0) {
            log.info("Expired sign-ins removed: count={}", removed);
        }
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
