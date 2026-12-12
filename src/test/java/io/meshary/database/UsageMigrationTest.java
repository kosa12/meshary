package io.meshary.database;

import java.nio.file.Path;
import java.sql.DriverManager;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class UsageMigrationTest {

    @Test
    void backfillsSharedBlobsAndSearchOrderAndRollsBackWithFiles(@TempDir Path directory) throws Exception {
        var url = "jdbc:sqlite:" + directory.resolve("meshary.db");
        Flyway.configure().dataSource(url, null, null).target("20").load().migrate();
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("PRAGMA foreign_keys = ON");
            sql.execute("INSERT INTO accounts (id, username, password_hash, role) VALUES ('a','owner','x','ADMIN')");
            sql.execute("INSERT INTO models (id,owner_id,title,created_at,updated_at) VALUES ('m','a','Gear',1,2)");
            sql.execute("INSERT INTO revisions (id,model_id,state,created_at) VALUES ('r','m','DRAFT',1)");
            sql.execute("INSERT INTO blobs (id,owner_id,sha256,size_bytes,state,touched_at) VALUES ('b','a','"
                    + "a".repeat(64) + "',7,'READY',1)");
            sql.execute("INSERT INTO revision_files (revision_id,id,model_id,owner_id,blob_id,relative_path,kind,created_at)"
                    + " VALUES ('r','1','m','a','b','a.stl','MESH',1),('r','2','m','a','b','b.stl','MESH',1)");
        }
        Flyway.configure().dataSource(url, null, null).load().migrate();
        try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
            sql.execute("PRAGMA foreign_keys = ON");
            assertThat(sql.executeQuery("SELECT 1 FROM model_search_docs WHERE owner_id='a' AND updated_at=2").next()).isTrue();
            sql.execute("UPDATE models SET updated_at=3");
            assertThat(sql.executeQuery("SELECT 1 FROM model_search_docs WHERE updated_at=3").next()).isTrue();
            db.setAutoCommit(false);
            sql.execute("DELETE FROM revision_files WHERE id='1'");
            assertThat(sql.executeQuery("SELECT 1 FROM accounts WHERE used_bytes=7 AND logical_bytes=7").next()).isTrue();
            sql.execute("DELETE FROM revision_files");
            assertThat(sql.executeQuery("SELECT 1 FROM accounts WHERE used_bytes=0 AND logical_bytes=0").next()).isTrue();
            db.rollback();
            assertThat(sql.executeQuery("SELECT 1 FROM accounts WHERE used_bytes=7 AND logical_bytes=14").next()).isTrue();
        }
    }
}
