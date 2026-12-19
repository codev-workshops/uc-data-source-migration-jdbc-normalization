package com.workshop.loanservice.migration;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Populates the modern tables from the legacy tables at startup.
 * Safe to run repeatedly because the migration skips rows that already exist.
 */
@Component
@ConditionalOnProperty(name = "loanservice.migration.run-on-startup", havingValue = "true", matchIfMissing = true)
public class MigrationStartupRunner implements ApplicationRunner {

    private final LegacyDataMigrationService migrationService;

    public MigrationStartupRunner(LegacyDataMigrationService migrationService) {
        this.migrationService = migrationService;
    }

    @Override
    public void run(ApplicationArguments args) {
        migrationService.migrate();
    }
}
