package com.workshop.loanservice.migration.utility;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Task 2 acceptance on the seed data: every field equals the expected file; re-run, IDs, backup and restore. */
class SeedMigrationIT extends MigrationTestSupport {

    @Test
    void everyFieldEqualsTheIndependentlyWrittenExpectedFile() throws Exception {
        assertThat(runner.migrate()).isZero();
        JsonNode expected = new ObjectMapper().readTree(new ClassPathResource("migration/expected-modern-rows.json").getInputStream());
        Map<String, String> sql = MigrationReconciliation.loadQueries();
        Map<String, String> keys = Map.of("borrowers", "external_id", "loan_products", "code",
                "loan_accounts", "account_number", "payments", "payment_id");
        for (Map.Entry<String, String> table : keys.entrySet()) {
            var rows = modern.queryForList(sql.get("i6-" + table.getKey()));
            assertThat(rows).hasSize(expected.get(table.getKey()).size());
            for (Map<String, Object> row : rows) {
                JsonNode want = expected.get(table.getKey()).get((String) row.get(table.getValue()));
                assertThat(want).as(table.getKey() + " " + row.get(table.getValue())).isNotNull();
                for (Iterator<Map.Entry<String, JsonNode>> it = want.fields(); it.hasNext(); ) {
                    Map.Entry<String, JsonNode> field = it.next();
                    Object stored = MigrationReconciliation.normalizeValue(row.get(field.getKey()));
                    String label = table.getKey() + ":" + row.get(table.getValue()) + "." + field.getKey();
                    if (field.getValue().isNull()) {
                        assertThat(stored).as(label).isNull();
                    } else if (stored instanceof BigDecimal decimal) {
                        assertThat(decimal.toPlainString()).as(label).isEqualTo(field.getValue().asText());
                    } else {
                        assertThat(String.valueOf(stored)).as(label).isEqualTo(field.getValue().asText());
                    }
                }
            }
        }
        assertThat(modern.queryForList("SELECT property_type FROM MODERN.loan_accounts", String.class)).doesNotContain("Unknown");
    }

    @Test
    void paymentIdsAreDerivedAndTheIdentityRestartsAboveThem() {
        assertThat(runner.migrate()).isZero();
        assertThat(runner.lastRun().generatedPaymentIds()).isEmpty();
        assertThat(runner.lastRun().identityRestarts()).containsEntry("payments", 2025120006L);
        modern.update("INSERT INTO MODERN.payments (loan_account_id, payment_id, payment_date, total_amount, type, status)"
                + " SELECT MIN(id), 'PMT-NEW', DATE '2026-01-01', 1, 'REGULAR', 'POSTED' FROM MODERN.loan_accounts");
        assertThat(modern.queryForObject("SELECT id FROM MODERN.payments WHERE payment_id = 'PMT-NEW'", Long.class))
                .isEqualTo(2025120006L);
    }

    @Test
    void aSecondRunInsertsNothing() {
        assertThat(runner.migrate()).isZero();
        assertThat(runner.migrate()).isZero();
        assertThat(count("borrowers") + count("loan_products") + count("loan_accounts") + count("payments")).isEqualTo(25);
        assertThat(changes("ALREADY_MIGRATED_SKIPPED")).hasSize(25);
        assertThat(runner.lastRun().counts().values()).allSatisfy(c -> assertThat(c).doesNotContainKey("inserted"));
    }

    @Test
    void verifiedBackupBeforeTheRunAndRestoreFromIt() throws Exception {
        assertThat(runner.migrate()).isZero();
        assertThat(runner.migrate()).isZero();
        BackupManifest withData = runner.lastRun().backup();
        assertThat(withData.modernCounts()).containsEntry("payments", 10L);
        assertThat(Files.readString(java.nio.file.Path.of(withData.directory(), "legacy.sql"))).contains("CDW_BORR_MSTR");
        modern.update("DELETE FROM MODERN.payments");
        assertThat(runner.restore(java.nio.file.Path.of(withData.directory()))).isZero();
        assertThat(count("payments")).isEqualTo(10);
        assertThat(runner.lastRun().status()).isEqualTo(MigrationRun.RESTORED);
    }

    @Test
    void theMigrateCommandExitsWithTheRunnersCode() {
        String name = "cmd-" + UUID.randomUUID();
        ConfigurableApplicationContext context = LoanServiceApplication.migrationApplication().run(
                LoanServiceApplication.withMigrationEnabled(new String[] {"--migrate",
                        "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                        "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY"),
                        "--app.migration.report-dir=target/migration-test/reports",
                        "--app.migration.audit-log=target/migration-test/migration-audit.log",
                        "--app.backup.dir=target/migration-test/backups"}));
        assertThat(SpringApplication.exit(context)).isZero();
    }
}
