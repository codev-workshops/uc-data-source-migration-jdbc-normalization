package com.workshop.loanservice.support;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

/**
 * Gives every Spring test context its own in-memory H2 database, so contexts in the same JVM
 * never share tables or rows (proposal section 7.7).
 */
@ActiveProfiles("test")
public abstract class IsolatedDatabaseTest {

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String url = "jdbc:h2:mem:loandb-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE";
        registry.add("spring.datasource.url", () -> url);
    }
}
