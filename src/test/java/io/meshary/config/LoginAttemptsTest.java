package io.meshary.config;

import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptsTest {

    @Test
    void reopensOnlyTheExpiredSlotAtTheWindowBoundary() {
        var clock = new AtomicLong();
        var attempts = new LoginAttempts(clock::get);
        assertThat(attempts.admit("owner", "10.0.0.1")).isTrue();
        clock.set(1);
        for (int attempt = 0; attempt < 11; attempt++) {
            assertThat(attempts.admit("owner", "10.0.0.1")).isTrue();
        }

        clock.set(LoginAttempts.WINDOW.toNanos() - 1);
        assertThat(attempts.admit("owner", "10.0.0.1")).isFalse();
        assertThat(attempts.admit("another-user", "10.0.0.2")).isTrue();
        clock.incrementAndGet();
        assertThat(attempts.admit("owner", "10.0.0.1")).isTrue();
        assertThat(attempts.admit("owner", "10.0.0.1")).isFalse();
        clock.incrementAndGet();
        assertThat(attempts.admit("owner", "10.0.0.1")).isTrue();
    }

    @Test
    void admitsAtMostTwelveConcurrentRequestsInTheSameWindow() {
        var attempts = new LoginAttempts(() -> 0);
        long accepted = IntStream.range(0, 64).parallel().filter(_ -> attempts.admit("owner", "10.0.0.1")).count();
        assertThat(accepted).isEqualTo(12);
    }

    @Test
    void boundsAttemptsAcrossDistinctUsernamesAndReleasesCapacity() {
        var clock = new AtomicLong();
        var attempts = new LoginAttempts(clock::get);
        for (int index = 0; index < 120; index++) {
            assertThat(attempts.admit("account-" + index, "10.0.1." + index)).isTrue();
        }
        assertThat(attempts.admit("another-account", "10.0.2.1")).isFalse();
        clock.set(LoginAttempts.WINDOW.toNanos());
        assertThat(attempts.admit("another-account", "10.0.2.1")).isTrue();
    }

    @Test
    void limitsOneAddressAcrossManyUsernamesWithoutBlockingOthers() {
        var attempts = new LoginAttempts(() -> 0);
        for (int index = 0; index < 30; index++) {
            assertThat(attempts.admit("guess-" + index, "203.0.113.9")).isTrue();
        }
        assertThat(attempts.admit("guess-30", "203.0.113.9")).isFalse();
        assertThat(attempts.admit("guess-30", "203.0.113.10")).isTrue();
    }
}
