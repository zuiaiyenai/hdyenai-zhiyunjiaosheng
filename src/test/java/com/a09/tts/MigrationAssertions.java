package com.a09.tts;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public final class MigrationAssertions {
    private MigrationAssertions() {}

    public static void assertComplete(JdbcTemplate jdbc) {
        Flyway flyway = Flyway.configure().dataSource(jdbc.getDataSource()).load();
        flyway.validate();
        var expected = Arrays.stream(flyway.info().all())
                .map(migration -> migration.getVersion().getVersion()).toList();
        var actual = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = 1 AND checksum IS NOT NULL ORDER BY installed_rank",
                String.class);
        assertEquals(expected, actual);
        assertTrue(actual.containsAll(List.of("9", "11", "12", "13", "16", "17")));
        for (int index = 0; index < actual.size(); index++) {
            assertEquals(Integer.toString(index + 1), actual.get(index));
        }
        assertEquals(-543191107, jdbc.queryForObject(
                "SELECT checksum FROM flyway_schema_history WHERE version = '13'", Integer.class));
        assertEquals(0, flyway.info().pending().length);
    }
}
