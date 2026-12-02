package com.workshop.loanservice.service;

import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModernModeStartupTest {

    @Test
    void modernModeRefusesToStartOnAnEmptyModernSchema() {
        String name = "empty-" + UUID.randomUUID();
        assertThatThrownBy(() -> new SpringApplicationBuilder(LoanServiceApplication.class).web(WebApplicationType.NONE)
                .run("--app.loan-service.mode=modern",
                        "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                        "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY")))
                .hasStackTraceContaining("MODERN schema has no data")
                .hasStackTraceContaining("--migrate");
    }

    @Test
    void migrateStillRunsWhenModeIsModernAndModernIsEmpty() {
        String name = "migrate-" + UUID.randomUUID();
        String[] args = LoanServiceApplication.withMigrationEnabled(new String[]{"--migrate",
                "--app.loan-service.mode=modern",
                "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY"),
                "--app.migration.report-dir=target/migration-test/reports",
                "--app.migration.audit-log=target/migration-test/migration-audit.log",
                "--app.backup.dir=target/migration-test/backups"});
        assertThat(SpringApplication.exit(LoanServiceApplication.migrationApplication().run(args))).isZero();
    }
}
