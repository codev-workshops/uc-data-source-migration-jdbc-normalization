package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:etltest-${random.uuid};DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:schema-modern.sql,classpath:etl-fixture-schema.sql",
        "spring.sql.init.data-locations=classpath:etl-fixture-data.sql",
        "migration.etl.enabled=true"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MigrationVerificationTest {

    @Autowired
    private LegacyDataMigrator migrator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BorrowerRepository borrowerRepository;

    @Autowired
    private LoanProductRepository loanProductRepository;

    @Autowired
    private LoanAccountRepository loanAccountRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    void reconcilesRowCountsAndZeroOrphanForeignKeys() {
        assertThat(borrowerRepository.count()).isEqualTo(count("CDW_BORR_MSTR")).isEqualTo(5);
        assertThat(loanProductRepository.count()).isEqualTo(count("CDW_LN_PROD")).isEqualTo(5);
        assertThat(loanAccountRepository.count()).isEqualTo(count("CDW_LN_ACCT")).isEqualTo(5);
        assertThat(paymentRepository.count()).isEqualTo(count("CDW_PMT_HIST")).isEqualTo(10);

        Integer orphanLoanBorrowers = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM loan_accounts a WHERE NOT EXISTS (SELECT 1 FROM borrowers b WHERE b.id = a.borrower_id)",
                Integer.class);
        Integer orphanLoanProducts = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM loan_accounts a WHERE NOT EXISTS (SELECT 1 FROM loan_products p WHERE p.id = a.product_id)",
                Integer.class);
        Integer orphanPayments = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments p WHERE NOT EXISTS (SELECT 1 FROM loan_accounts a WHERE a.id = p.loan_account_id)",
                Integer.class);

        assertThat(orphanLoanBorrowers).isZero();
        assertThat(orphanLoanProducts).isZero();
        assertThat(orphanPayments).isZero();
        assertThat(count("etl_rejects")).isZero();
    }

    @Test
    void rerunningMigratorIsIdempotent() {
        LegacyDataMigrator.MigrationReport secondRun = migrator.migrate();

        secondRun.tables().values().forEach(stats -> {
            assertThat(stats.inserted()).isZero();
            assertThat(stats.updated()).isZero();
            assertThat(stats.rejected()).isZero();
        });

        assertThat(borrowerRepository.count()).isEqualTo(5);
        assertThat(loanProductRepository.count()).isEqualTo(5);
        assertThat(loanAccountRepository.count()).isEqualTo(5);
        assertThat(paymentRepository.count()).isEqualTo(10);
    }

    @Test
    void recordsExpectedEtlRejectsWithoutAbortingValidRows() {
        // 1. Malformed credit score on new borrower
        jdbcTemplate.update(
                "INSERT INTO CDW_BORR_MSTR VALUES ('B-BAD-1', 'Bad', 'Score', NULL, 'ENC_BAD', '01/01/1980', '1 Main', NULL, 'City', 'IL', '60001', '555-0000', 'bad@email.com', 'ABC', 'EMPLOYED', '50,000', '01/10/2026', '01/10/2026', 'ACT', 'PRI')");
        // 2. Orphan borrower FK on new loan account
        jdbcTemplate.update(
                "INSERT INTO CDW_LN_ACCT VALUES ('LN-ORPHAN-1', 'B-MISSING', 'No', 'Body', '0000', 'FXD30', '100,000', '90,000.00', '5.000', '360', '536.82', '01/01/2026', '01/01/2056', '02/01/2026', '03/01/2026', 'ACT', '0', '0.00', '80.0', '1 Main', 'City', 'IL', '60001', 'SFR', '125,000', '01/10/2026', '01/10/2026')");
        // 3. Invalid payment status code
        jdbcTemplate.update(
                "INSERT INTO CDW_PMT_HIST VALUES ('PMT-BAD-1', 'LN-2019-00142', '01/15/2026', '1,487.02', '460.00', '1,027.02', '0.00', '0.00', 'REG', 'XYZ', '01/14/2026', '01/15/2026', '01/15/2026', '01/15/2026')");

        LegacyDataMigrator.MigrationReport report = migrator.migrate();

        assertThat(report.profile().unparseableRows()).isGreaterThanOrEqualTo(2);
        assertThat(report.profile().orphanForeignKeys()).isGreaterThanOrEqualTo(1);
        assertThat(report.tables().get(LegacyDataMigrator.TABLE_BORROWERS).rejected()).isEqualTo(1);
        assertThat(report.tables().get(LegacyDataMigrator.TABLE_LOANS).rejected()).isEqualTo(1);
        assertThat(report.tables().get(LegacyDataMigrator.TABLE_PAYMENTS).rejected()).isEqualTo(1);

        List<Map<String, Object>> rejects = jdbcTemplate.queryForList(
                "SELECT source_table, legacy_pk, column_name, reason, raw_value FROM etl_rejects ORDER BY id");
        assertThat(rejects).hasSize(3);
        assertThat(rejects).extracting(r -> r.get("LEGACY_PK"))
                .containsExactly("B-BAD-1", "LN-ORPHAN-1", "PMT-BAD-1");
        assertThat(rejects).extracting(r -> r.get("COLUMN_NAME"))
                .containsExactly("BORR_CRDT_SCR", "BORR_ID", "PMT_STAT_CD");
    }

    @Test
    void incrementalWatermarkPicksUpNewAndUpdatedRows() {
        // Insert new borrower + update existing borrower with UPDT_DT newer than watermark (11/03/2025)
        jdbcTemplate.update(
                "INSERT INTO CDW_BORR_MSTR VALUES ('B-10006', 'Alicia', 'Vega', 'K', 'ENC_XXX_006', '05/12/1988', '450 Birch Blvd', NULL, 'Seattle', 'WA', '98101', '206-555-0188', 'a.vega@email.com', '795', 'EMPLOYED', '135,000', '01/15/2026', '01/15/2026', 'ACT', 'PRI')");
        jdbcTemplate.update(
                "UPDATE CDW_BORR_MSTR SET BORR_CRDT_SCR = '760', BORR_UPDT_DT = '01/15/2026' WHERE BORR_ID = 'B-10001'");

        LegacyDataMigrator.MigrationReport report = migrator.migrate();
        LegacyDataMigrator.TableStats borrStats = report.tables().get(LegacyDataMigrator.TABLE_BORROWERS);

        assertThat(borrStats.inserted()).isEqualTo(1);
        assertThat(borrStats.updated()).isEqualTo(1);
        assertThat(borrStats.skipped()).isEqualTo(4);
        assertThat(borrStats.rejected()).isZero();

        assertThat(borrowerRepository.count()).isEqualTo(6);
        Borrower updated = borrowerRepository.findByExternalId("B-10001").orElseThrow();
        assertThat(updated.getCreditScore()).isEqualTo(760);

        Date watermark = jdbcTemplate.queryForObject(
                "SELECT last_watermark FROM etl_state WHERE source_table = ?",
                Date.class,
                LegacyDataMigrator.TABLE_BORROWERS);
        assertThat(watermark.toLocalDate()).isEqualTo(LocalDate.of(2026, 1, 15));
    }

    private long count(String table) {
        Long cnt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return cnt != null ? cnt : 0L;
    }
}
