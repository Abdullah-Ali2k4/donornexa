package org.donornexa.backend.repository;

import org.donornexa.backend.service.CooldownDaysProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.OptionalInt;

@Repository
public class SystemSettingRepository implements CooldownDaysProvider {
    public static final String KEY_COOLDOWN_DAYS = "cooldown_days";

    private final JdbcTemplate jdbc;

    public SystemSettingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public OptionalInt findCooldownDays() {
        List<String> values = jdbc.queryForList("""
                SELECT setting_value
                FROM system_settings
                WHERE setting_key = ?
                """, String.class, KEY_COOLDOWN_DAYS);
        if (values.isEmpty() || values.get(0) == null) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(Integer.parseInt(values.get(0).trim()));
    }

    public void upsertSetting(String key, String value, long actorUserId, OffsetDateTime updatedAt) {
        int updated = jdbc.update("""
                UPDATE system_settings
                SET setting_value = ?, updated_by = ?, updated_at = ?
                WHERE setting_key = ?
                """, value, actorUserId, updatedAt, key);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO system_settings(setting_key, setting_value, updated_by, updated_at)
                    VALUES (?, ?, ?, ?)
                    """, key, value, actorUserId, updatedAt);
        }
    }
}
