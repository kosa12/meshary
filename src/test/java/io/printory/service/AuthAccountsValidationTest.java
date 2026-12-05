package io.printory.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthAccountsValidationTest {

    @Test
    void acceptsAsciiUsernamesAtBothLengthBoundaries() {
        assertThat(AuthAccounts.validUsername("A02")).isTrue();
        assertThat(AuthAccounts.validUsername("A".repeat(32))).isTrue();
        assertThat(AuthAccounts.validUsername("Admin_01-Local.test")).isTrue();
        assertThat(AuthAccounts.validUsername(" Owner ")).isTrue();
    }

    @Test
    void rejectsMissingOversizedAndConfusableUsernames() {
        assertThat(AuthAccounts.validUsername(null)).isFalse();
        assertThat(AuthAccounts.validUsername("ab")).isFalse();
        assertThat(AuthAccounts.validUsername("a".repeat(33))).isFalse();
        assertThat(AuthAccounts.validUsername("_owner")).isFalse();
        assertThat(AuthAccounts.validUsername("own er")).isFalse();
        assertThat(AuthAccounts.validUsername("Karl")).isFalse();
    }

    @Test
    void rejectsCredentialsOutsideBcryptsUtf8ByteLimit() {
        assertThat(AuthAccounts.validLoginPassword(null)).isFalse();
        assertThat(AuthAccounts.validLoginPassword("")).isFalse();
        assertThat(AuthAccounts.validLoginPassword("bad\0password")).isFalse();
        assertThat(AuthAccounts.validLoginPassword("a".repeat(72))).isTrue();
        assertThat(AuthAccounts.validLoginPassword("a".repeat(73))).isFalse();
        assertThat(AuthAccounts.validLoginPassword("é".repeat(36))).isTrue();
        assertThat(AuthAccounts.validLoginPassword("é".repeat(37))).isFalse();
    }

    @Test
    void countsCodePointsForTheMinimumSetupPasswordLength() {
        assertThat(AuthAccounts.validSetupPassword("🔑".repeat(11))).isFalse();
        assertThat(AuthAccounts.validSetupPassword("🔑".repeat(12))).isTrue();
        assertThat(AuthAccounts.validSetupPassword("🔑".repeat(19))).isFalse();
    }
}
