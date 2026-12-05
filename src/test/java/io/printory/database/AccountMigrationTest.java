package io.printory.database;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class AccountMigrationTest {

    @TempDir
    Path directory;

    @Test
    void upgradesTheExistingAdministratorWithoutChangingCredentials() throws Exception {
        var url = "jdbc:sqlite:" + directory.resolve("printory.db");
        Flyway.configure().dataSource(url, null, null).target("2").load().migrate();
        var id = UUID.randomUUID().toString();
        var passwordHash = new BCryptPasswordEncoder().encode("fixture-upgrade-password");
        try (var connection = DriverManager.getConnection(url);
             var insert = connection.prepareStatement(
                     "INSERT INTO accounts (id, username, password_hash, role) VALUES (?, ?, ?, ?)")) {
            insert.setString(1, id);
            insert.setString(2, "existing-admin");
            insert.setString(3, passwordHash);
            insert.setString(4, "ADMIN");
            insert.executeUpdate();
        }

        assertThat(Flyway.configure().dataSource(url, null, null).target("3").load().migrate().migrationsExecuted).isEqualTo(1);
        try (var connection = DriverManager.getConnection(url);
             var statement = connection.createStatement();
             var account = statement.executeQuery("SELECT id, username, password_hash, role, enabled, auth_generation FROM accounts")) {
            assertThat(account.next()).isTrue();
            assertThat(account.getString("id")).isEqualTo(id);
            assertThat(account.getString("username")).isEqualTo("existing-admin");
            assertThat(account.getString("password_hash")).isEqualTo(passwordHash);
            assertThat(account.getString("role")).isEqualTo("ADMIN");
            assertThat(account.getInt("enabled")).isEqualTo(1);
            assertThat(account.getInt("auth_generation")).isZero();
            assertThat(account.next()).isFalse();
        }
    }
}
