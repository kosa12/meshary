package io.printory.database;

import java.nio.file.Path;
import java.sql.DriverManager;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class SearchMigrationTest {

    @TempDir
    Path directory;

    @Test
    void indexesModelsThatExistedBeforeTheSearchMigration() throws Exception {
        var url = "jdbc:sqlite:" + directory.resolve("printory.db");
        Flyway.configure().dataSource(url, null, null).target("8").load().migrate();
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO accounts (id, username, password_hash, role) VALUES ('a1', 'owner', 'x', 'ADMIN')");
            statement.execute("INSERT INTO models (id, owner_id, title, description, created_at, updated_at) "
                    + "VALUES ('m1', 'a1', 'Planetary gear', 'Compact reducer', 1, 1)");
            statement.execute("INSERT INTO models (id, owner_id, title, created_at, updated_at) VALUES ('m2', 'a1', 'Plain', 1, 1)");
            statement.execute("INSERT INTO labels (id, owner_id, kind, name, normalized_name, created_at, updated_at) "
                    + "VALUES ('l1', 'a1', 'TAG', 'Printable', 'printable', 1, 1)");
            statement.execute("INSERT INTO model_labels (model_id, label_id, owner_id, created_at) VALUES ('m1', 'l1', 'a1', 1)");
        }

        assertThat(Flyway.configure().dataSource(url, null, null).target("9").load().migrate().migrationsExecuted).isEqualTo(1);
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            assertThat(matches(statement, "reducer")).containsExactly("m1");
            assertThat(matches(statement, "printable")).containsExactly("m1");
            assertThat(matches(statement, "plain")).containsExactly("m2");
            statement.execute("UPDATE models SET title = 'Renamed gear' WHERE id = 'm2'");
            statement.execute("DELETE FROM models WHERE id = 'm1'");
            assertThat(matches(statement, "reducer")).isEmpty();
            assertThat(matches(statement, "renamed")).containsExactly("m2");
            try (var leftovers = statement.executeQuery("SELECT count(*) FROM model_search_docs")) {
                assertThat(leftovers.next()).isTrue();
                assertThat(leftovers.getInt(1)).isEqualTo(1);
            }
        }
    }

    private static java.util.List<String> matches(java.sql.Statement statement, String word) throws Exception {
        var ids = new java.util.ArrayList<String>();
        try (var rows = statement.executeQuery("SELECT d.model_id FROM model_search JOIN model_search_docs d "
                + "ON d.doc_id = model_search.rowid WHERE model_search MATCH '\"" + word + "\"*' ORDER BY d.model_id")) {
            while (rows.next()) {
                ids.add(rows.getString(1));
            }
        }
        return ids;
    }
}
