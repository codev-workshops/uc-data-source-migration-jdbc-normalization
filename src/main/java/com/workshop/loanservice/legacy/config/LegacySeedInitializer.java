package com.workshop.loanservice.legacy.config;

import org.springframework.boot.jdbc.init.DataSourceScriptDatabaseInitializer;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.boot.sql.init.DatabaseInitializationSettings;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;

/**
 * Runs the unchanged {@code schema-legacy.sql} and {@code data-legacy.sql} once, while the legacy
 * schema has no tables, so the file database is seeded on first start and never written again.
 */
@Deprecated
public class LegacySeedInitializer extends DataSourceScriptDatabaseInitializer {

    private final JdbcTemplate jdbc;
    private final String schema;

    public LegacySeedInitializer(DataSource dataSource, String schema) {
        super(dataSource, settings());
        this.jdbc = new JdbcTemplate(dataSource);
        this.schema = schema;
    }

    @Override
    public boolean initializeDatabase() {
        return !hasTables() && super.initializeDatabase();
    }

    boolean hasTables() {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ?", Integer.class, schema);
        return count != null && count > 0;
    }

    private static DatabaseInitializationSettings settings() {
        DatabaseInitializationSettings settings = new DatabaseInitializationSettings();
        settings.setSchemaLocations(List.of("classpath:schema-legacy.sql"));
        settings.setDataLocations(List.of("classpath:data-legacy.sql"));
        settings.setMode(DatabaseInitializationMode.ALWAYS);
        return settings;
    }
}
