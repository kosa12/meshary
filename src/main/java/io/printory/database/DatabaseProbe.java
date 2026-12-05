package io.printory.database;

import lombok.extern.slf4j.Slf4j;
import org.jooq.DSLContext;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Component;

import static io.printory.database.generated.Tables.PRINTORY_DATABASE_PROBE;

@Component
@DependsOnDatabaseInitialization
@Slf4j
class DatabaseProbe implements InitializingBean {

    private final DSLContext database;

    DatabaseProbe(DSLContext database) {
        this.database = database;
    }

    @Override
    public void afterPropertiesSet() {
        var marker = database.select(PRINTORY_DATABASE_PROBE.MARKER)
                .from(PRINTORY_DATABASE_PROBE)
                .fetchSingle().value1();

        database.transaction(configuration -> {
            var sql = configuration.dsl();
            sql.execute("CREATE VIRTUAL TABLE temp.printory_fts5_probe USING fts5(body)");
            sql.execute("INSERT INTO temp.printory_fts5_probe (body) VALUES (?)", "Printory database probe");
            var matches = sql.fetchSingle(
                    "SELECT count(*) FROM temp.printory_fts5_probe WHERE body MATCH ?", marker).get(0, int.class);
            if (matches != 1) {
                throw new IllegalStateException("SQLite FTS5 startup probe failed");
            }
            sql.execute("DROP TABLE temp.printory_fts5_probe");
        });
        log.info("SQLite migrations, jOOQ query, and FTS5 probe passed");
    }
}
