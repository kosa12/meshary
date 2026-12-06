package io.meshary.config;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.function.LongSupplier;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
final class LoginAttempts {

    static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int ACCOUNT_LIMIT = 12;
    private static final int ADDRESS_LIMIT = 30;
    private static final int GLOBAL_LIMIT = 120;

    private final LongSupplier nanoTime;
    private final ArrayDeque<Attempt> attempts = new ArrayDeque<>();

    /** Admits a sign-in attempt unless this account, this client address or the whole instance has used its quota. */
    synchronized boolean admit(String username, String address) {
        long now = nanoTime.getAsLong();
        while (!attempts.isEmpty() && now - attempts.getFirst().time() >= WINDOW.toNanos()) {
            attempts.removeFirst();
        }
        if (attempts.size() >= GLOBAL_LIMIT) {
            return false;
        }
        long accountAttempts = attempts.stream().filter(attempt -> attempt.username().equals(username)).count();
        if (accountAttempts >= ACCOUNT_LIMIT) {
            return false;
        }
        long addressAttempts = attempts.stream().filter(attempt -> attempt.address().equals(address)).count();
        if (addressAttempts >= ADDRESS_LIMIT) {
            return false;
        }
        attempts.addLast(new Attempt(username, address, now));
        return true;
    }

    private record Attempt(String username, String address, long time) {}
}
