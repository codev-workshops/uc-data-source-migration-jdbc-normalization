package com.workshop.loanservice.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final TransactionTemplate transactionTemplate;

    public DataMigrationRunner(DataMigrationService migrationService,
                               MigrationValidator validator,
                               @Value("${migration.fail-on-validation-error:true}") boolean failOnValidationError,
                               PlatformTransactionManager transactionManager) {
        this.migrationService = migrationService;
        this.validator = validator;
        this.failOnValidationError = failOnValidationError;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void afterSingletonsInstantiated() {
        // Migration and validation share one transaction so a rejected migration is rolled back.
        transactionTemplate.executeWithoutResult(status -> {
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
        });
    }
}
