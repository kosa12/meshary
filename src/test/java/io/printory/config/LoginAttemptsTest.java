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
        assertThat(attempts.admit("owner")).isTrue();
        clock.set(1);
        for (int attempt = 0; attempt < 11; attempt++) {
            assertThat(attempts.admit("owner")).isTrue();
        }

        clock.set(LoginAttempts.WINDOW.toNanos() - 1);
        assertThat(attempts.admit("owner")).isFalse();
        assertThat(attempts.admit("another-user")).isTrue();
        clock.incrementAndGet();
        assertThat(attempts.admit("owner")).isTrue();
        assertThat(attempts.admit("owner")).isFalse();
        clock.incrementAndGet();
        assertThat(attempts.admit("owner")).isTrue();
    }

    @Test
    void admitsAtMostTwelveConcurrentRequestsInTheSameWindow() {
        var attempts = new LoginAttempts(() -> 0);
        long accepted = IntStream.range(0, 64).parallel().filter(request -> attempts.admit("owner")).count();
        assertThat(accepted).isEqualTo(12);
    }

    @Test
    void boundsAttemptsAcrossDistinctUsernamesAndReleasesCapacity() {
        var clock = new AtomicLong();
        var attempts = new LoginAttempts(clock::get);
        for (int index = 0; index < 120; index++) {
            assertThat(attempts.admit("account-" + index)).isTrue();
        }
        assertThat(attempts.admit("another-account")).isFalse();
        clock.set(LoginAttempts.WINDOW.toNanos());
        assertThat(attempts.admit("another-account")).isTrue();
    }
}
