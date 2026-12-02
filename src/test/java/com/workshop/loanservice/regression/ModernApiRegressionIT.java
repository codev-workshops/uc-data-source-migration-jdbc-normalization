package com.workshop.loanservice.regression;

import com.workshop.loanservice.migration.utility.MigrationRunner;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** The same 20 golden cases in {@code mode=modern}, after {@code --migrate}: exact except ID1 and ID2. */
@TestPropertySource(properties = {
        "app.loan-service.mode=modern", "app.loan-service.fail-on-empty-modern=false", "app.migration.enabled=true",
        "app.migration.report-dir=target/migration-test/reports",
        "app.migration.audit-log=target/migration-test/migration-audit.log", "app.backup.dir=target/migration-test/backups"})
class ModernApiRegressionIT extends ApiRegressionIT {

    @Autowired
    MigrationRunner runner;

    @BeforeAll
    void migrate() {
        assertThat(runner.migrate()).as("--migrate on the seed data").isZero();
    }

    @Override
    protected String strictness() {
        return "approved";
    }

    @Override
    protected String label() {
        return LABEL + "-modern";
    }
}
