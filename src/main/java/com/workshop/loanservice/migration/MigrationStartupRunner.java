package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Runs the migration when {@code app.migration.run-on-startup=true}. Implemented as a
 * {@link SmartInitializingSingleton} rather than a CommandLineRunner so it completes after both
 * datasources are initialized but before the embedded web server starts accepting requests; a
 * CommandLineRunner runs after the server is up and modern mode would briefly serve an empty schema.
 */
@Component
@ConditionalOnProperty(prefix = "app.migration", name = "run-on-startup", havingValue = "true")
public class MigrationStartupRunner implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(MigrationStartupRunner.class);

    private final MigrationService migrationService;
    private final AppProperties properties;

    public MigrationStartupRunner(MigrationService migrationService, AppProperties properties) {
        this.migrationService = migrationService;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        log.info("app.migration.run-on-startup=true: migrating legacy data into the modern schema");
        MigrationResult result = migrationService.migrate();
        if (!result.reconciliation().passed() && properties.getMigration().isFailOnReconciliationFailure()) {
            throw new IllegalStateException("Startup migration " + result.runId()
                    + " failed reconciliation; see migration_report / RECON log lines");
        }
    }
}
