package com.workshop.loanservice.support;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

/**
 * Each Spring test context gets its own in-memory database; both data sources share its one generated
 * name, so cross-schema SQL still works and tests never touch {@code ./data/db/} (proposal section 7.7).
 */
@ActiveProfiles("test")
public abstract class IsolatedDatabaseTest {

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String name = "loandb-" + UUID.randomUUID();
        registry.add("spring.datasource.url", () -> url(name, "MODERN"));
        registry.add("app.datasource.legacy.url", () -> url(name, "LEGACY"));
    }

    public static String url(String name, String schema) {
        return "jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE"
                + ";INIT=CREATE SCHEMA IF NOT EXISTS " + schema + "\\;SET SCHEMA " + schema;
    }
}
