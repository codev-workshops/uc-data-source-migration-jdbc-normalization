package com.workshop.loanservice.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Runs the legacy → modern migration at startup and reconciles the result.
 * Runs once all singletons exist but before the web server starts, so no request sees empty tables.
 */
@Component
@ConditionalOnProperty(name = "migration.run-on-startup", havingValue = "true", matchIfMissing = true)
public class DataMigrationRunner implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(DataMigrationRunner.class);

    private final DataMigrationService migrationService;
    private final MigrationValidator validator;
    private final boolean failOnValidationError;

    public DataMigrationRunner(DataMigrationService migrationService,
                               MigrationValidator validator,
                               @Value("${migration.fail-on-validation-error:true}") boolean failOnValidationError) {
        this.migrationService = migrationService;
        this.validator = validator;
        this.failOnValidationError = failOnValidationError;
    }

    @Override
    public void afterSingletonsInstantiated() {
        MigrationReport report = migrationService.migrate();
        List<String> problems = validator.validate();
        if (problems.isEmpty() && !report.hasErrors()) {
            log.info("Migration validation passed: legacy and modern tables reconcile");
            return;
        }
        problems.forEach(p -> log.error("Migration validation: {}", p));
        if (failOnValidationError) {
            throw new IllegalStateException("Legacy → modern migration failed validation: " + problems + "\n" + report);
        }
    }
}
