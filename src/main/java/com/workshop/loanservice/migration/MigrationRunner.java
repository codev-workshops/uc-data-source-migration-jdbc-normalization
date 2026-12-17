package com.workshop.loanservice.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Copies legacy data into the modern schema at startup and refuses to start
 * if the two data sources do not reconcile.
 */
@Component
@ConditionalOnProperty(name = "app.migration.run-on-startup", havingValue = "true")
public class MigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrationRunner.class);

    private final LegacyToModernMigrator migrator;

    public MigrationRunner(LegacyToModernMigrator migrator) {
        this.migrator = migrator;
    }

    @Override
    public void run(ApplicationArguments args) {
        MigrationReport report = migrator.migrate();
        log.info("{}", report);
        if (!report.isValid()) {
            throw new IllegalStateException("Legacy-to-modern migration did not reconcile:\n" + report);
        }
    }
}
