package io.meshary.repository;

import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.INSTANCE_SETTINGS;

@Repository
@RequiredArgsConstructor
public class SettingsRepository {

    private final DSLContext database;

    public Optional<String> find(String key) {
        return database.select(INSTANCE_SETTINGS.SETTING_VALUE).from(INSTANCE_SETTINGS)
                .where(INSTANCE_SETTINGS.SETTING_KEY.eq(key)).fetchOptional(INSTANCE_SETTINGS.SETTING_VALUE);
    }

    public void put(String key, String value) {
        database.insertInto(INSTANCE_SETTINGS, INSTANCE_SETTINGS.SETTING_KEY, INSTANCE_SETTINGS.SETTING_VALUE)
                .values(key, value).onConflict(INSTANCE_SETTINGS.SETTING_KEY).doUpdate()
                .set(INSTANCE_SETTINGS.SETTING_VALUE, value).execute();
    }

    public void delete(String key) {
        database.deleteFrom(INSTANCE_SETTINGS).where(INSTANCE_SETTINGS.SETTING_KEY.eq(key)).execute();
    }
}
