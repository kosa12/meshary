package io.printory.config;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.function.LongSupplier;

import lombok.RequiredArgsConstructor;

// shortcut: the only account shares one login limit; key by account when account management lands.
@RequiredArgsConstructor
final class LoginAttempts {

    static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int LIMIT = 12;

    private final LongSupplier nanoTime;
    private final ArrayDeque<Long> attempts = new ArrayDeque<>();

    synchronized boolean admit() {
        long now = nanoTime.getAsLong();
        while (!attempts.isEmpty() && now - attempts.getFirst() >= WINDOW.toNanos()) {
            attempts.removeFirst();
        }
        if (attempts.size() >= LIMIT) {
            return false;
        }
        attempts.addLast(now);
        return true;
    }
}
