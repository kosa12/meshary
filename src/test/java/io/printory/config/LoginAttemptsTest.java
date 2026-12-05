package io.printory.config;

import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptsTest {

    @Test
    void reopensOnlyTheExpiredSlotAtTheWindowBoundary() {
        var clock = new AtomicLong();
        var attempts = new LoginAttempts(clock::get);
        assertThat(attempts.admit()).isTrue();
        clock.set(1);
        for (int attempt = 0; attempt < 11; attempt++) {
            assertThat(attempts.admit()).isTrue();
        }

        clock.set(LoginAttempts.WINDOW.toNanos() - 1);
        assertThat(attempts.admit()).isFalse();
        clock.incrementAndGet();
        assertThat(attempts.admit()).isTrue();
        assertThat(attempts.admit()).isFalse();
        clock.incrementAndGet();
        assertThat(attempts.admit()).isTrue();
    }

    @Test
    void admitsAtMostTwelveConcurrentRequestsInTheSameWindow() {
        var attempts = new LoginAttempts(() -> 0);
        long accepted = IntStream.range(0, 64).parallel().filter(request -> attempts.admit()).count();
        assertThat(accepted).isEqualTo(12);
    }
}
