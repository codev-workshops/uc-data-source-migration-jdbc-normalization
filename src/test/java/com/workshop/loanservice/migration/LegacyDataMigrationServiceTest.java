package com.workshop.loanservice.migration;

import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.service.LoanService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static com.workshop.loanservice.migration.LegacyDataMigrationService.BORROWERS;
import static com.workshop.loanservice.migration.LegacyDataMigrationService.LOAN_ACCOUNTS;
import static com.workshop.loanservice.migration.LegacyDataMigrationService.LOAN_PRODUCTS;
import static com.workshop.loanservice.migration.LegacyDataMigrationService.PAYMENTS;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The startup runner has already migrated the seed data when this context starts.
 */
@SpringBootTest
class LegacyDataMigrationServiceTest {

    @Autowired private LegacyDataMigrationService migrationService;
    @Autowired private LoanService loanService;
    @Autowired private BorrowerRepository borrowers;
    @Autowired private LoanProductRepository products;
    @Autowired private LoanAccountRepository accounts;
    @Autowired private PaymentRepository payments;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void migratesExactRowCounts() {
        assertThat(borrowers.count()).isEqualTo(5);
        assertThat(products.count()).isEqualTo(5);
        assertThat(accounts.count()).isEqualTo(5);
        assertThat(payments.count()).isEqualTo(10);
        assertThat(count("CDW_BORR_MSTR")).isEqualTo(borrowers.count());
        assertThat(count("CDW_LN_PROD")).isEqualTo(products.count());
        assertThat(count("CDW_LN_ACCT")).isEqualTo(accounts.count());
        assertThat(count("CDW_PMT_HIST")).isEqualTo(payments.count());
    }

    @Test
    void totalAmountsMatchLegacy() {
        assertSumsMatch("CDW_LN_ACCT", "LN_ORIG_AMT", "loan_accounts", "original_amount");
        assertSumsMatch("CDW_LN_ACCT", "LN_CURR_BAL", "loan_accounts", "current_balance");
        assertSumsMatch("CDW_LN_ACCT", "LN_PMT_AMT", "loan_accounts", "monthly_payment");
        assertSumsMatch("CDW_LN_ACCT", "LN_ESCROW_BAL", "loan_accounts", "escrow_balance");
        assertSumsMatch("CDW_LN_ACCT", "PROP_APRS_VAL", "loan_accounts", "appraised_value");
        assertSumsMatch("CDW_BORR_MSTR", "BORR_ANN_INCM", "borrowers", "annual_income");
        assertSumsMatch("CDW_LN_PROD", "PROD_MAX_AMT", "loan_products", "max_amount");
        assertSumsMatch("CDW_PMT_HIST", "PMT_AMT", "payments", "total_amount");
        assertSumsMatch("CDW_PMT_HIST", "PMT_PRIN_AMT", "payments", "principal_amount");
        assertSumsMatch("CDW_PMT_HIST", "PMT_INT_AMT", "payments", "interest_amount");
        assertSumsMatch("CDW_PMT_HIST", "PMT_ESCROW_AMT", "payments", "escrow_amount");
        assertSumsMatch("CDW_PMT_HIST", "PMT_LATE_FEE", "payments", "late_fee");
    }

    @Test
    void paymentTotalsAreCopiedAsRecordedNotRecalculated() {
        // Legacy LN-2019-00142 payments: principal + interest + escrow = 1,887.02 but the recorded total is 1,487.02.
        for (String id : List.of("PMT-2025120001", "PMT-2025110001")) {
            Payment p = payments.findByExternalId(id).orElseThrow();
            assertThat(p.getTotalAmount()).isEqualByComparingTo("1487.02");
            BigDecimal components = p.getPrincipalAmount().add(p.getInterestAmount()).add(p.getEscrowAmount());
            assertThat(components).isEqualByComparingTo("1887.02");
        }
    }

    @Test
    void lateFeeIsKeptSeparateFromTotal() {
        Payment p = payments.findByExternalId("PMT-2025110003").orElseThrow();
        assertThat(p.getLateFee()).isEqualByComparingTo("47.50");
        assertThat(p.getTotalAmount()).isEqualByComparingTo("1077.05");
    }

    @Test
    @Transactional
    void foreignKeysPointAtTheRightParents() {
        Payment p = payments.findByExternalId("PMT-2025120003").orElseThrow();
        assertThat(p.getLoanAccount().getAccountNumber()).isEqualTo("LN-2018-00089");
        var acct = accounts.findByAccountNumber("LN-2018-00089").orElseThrow();
        assertThat(acct.getBorrower().getExternalId()).isEqualTo("B-10003");
        assertThat(acct.getProduct().getCode()).isEqualTo("ARM51");
    }

    @Test
    @Transactional
    void rerunSkipsExistingRows() {
        MigrationReport report = migrationService.migrate();

        assertThat(report.getErrors()).isEmpty();
        assertThat(report.table(BORROWERS).getInserted()).isZero();
        assertThat(report.table(BORROWERS).getSkippedExisting()).isEqualTo(5);
        assertThat(report.table(LOAN_PRODUCTS).getSkippedExisting()).isEqualTo(5);
        assertThat(report.table(LOAN_ACCOUNTS).getSkippedExisting()).isEqualTo(5);
        assertThat(report.table(PAYMENTS).getSkippedExisting()).isEqualTo(10);
        assertThat(payments.count()).isEqualTo(10);
    }

    @Test
    @Transactional
    void malformedAndOrphanRowsAreRejectedWithoutBlockingValidRows() {
        jdbc.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_DOB_DT) "
                + "VALUES ('B-BAD-DOB', 'Bad', 'Date', '02/30/1980')");
        jdbc.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_ANN_INCM, BORR_CRDT_SCR) "
                + "VALUES ('B-SPARSE', 'Sparse', 'Record', '  ', NULL)");
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-ORPHAN', 'LN-MISSING', '12/01/2025', '100.00', 'REG', 'PST')");
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-BADAMT', 'LN-2019-00142', '12/01/2025', 'abc', 'REG', 'PST')");

        MigrationReport report = migrationService.migrate();

        assertThat(report.table(BORROWERS).getInserted()).isEqualTo(1);
        assertThat(report.table(BORROWERS).getRejected()).isEqualTo(1);
        assertThat(report.table(PAYMENTS).getRejected()).isEqualTo(2);
        assertThat(report.getErrors()).anyMatch(e -> e.contains("B-BAD-DOB") && e.contains("BORR_DOB_DT"));
        assertThat(report.getErrors()).anyMatch(e -> e.contains("PMT-ORPHAN") && e.contains("LN_ACCT_NBR"));
        assertThat(report.getErrors()).anyMatch(e -> e.contains("PMT-BADAMT") && e.contains("PMT_AMT"));

        var sparse = borrowers.findByExternalId("B-SPARSE").orElseThrow();
        assertThat(sparse.getAnnualIncome()).isNull();
        assertThat(sparse.getCreditScore()).isNull();
        assertThat(borrowers.count()).isEqualTo(6);
        assertThat(payments.count()).isEqualTo(10);
    }

    @Test
    @Transactional
    void valuesThatDoNotFitTheModernColumnRejectOnlyTheirRow() {
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-SCALE', 'LN-2019-00142', '12/01/2025', '100.125', 'REG', 'PST')");
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-OVERFLOW', 'LN-2019-00142', '12/01/2025', '123,456,789.00', 'REG', 'PST')");
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-FITS', 'LN-2019-00142', '12/02/2025', '99,999,999.99', 'REG', 'PST')");

        MigrationReport report = migrationService.migrate();

        assertThat(report.table(PAYMENTS).getInserted()).isEqualTo(1);
        assertThat(report.table(PAYMENTS).getRejected()).isEqualTo(2);
        assertThat(report.getErrors()).anyMatch(e -> e.contains("PMT-SCALE") && e.contains("DECIMAL(10,2)"));
        assertThat(report.getErrors()).anyMatch(e -> e.contains("PMT-OVERFLOW") && e.contains("DECIMAL(10,2)"));
        assertThat(payments.count()).isEqualTo(11);
    }

    @Test
    @Transactional
    void keysThatOnlyDifferBySpacesAreRejectedNotMerged() {
        jdbc.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM) VALUES ('B-AMB', 'Ann', 'One')");
        jdbc.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM) VALUES ('B-AMB ', 'Bob', 'Two')");
        jdbc.update("INSERT INTO CDW_LN_ACCT (LN_ACCT_NBR, BORR_ID, PROD_CD, LN_ORIG_AMT, LN_CURR_BAL, LN_INT_RT, "
                + "LN_TERM_MOS, LN_PMT_AMT, LN_ORIG_DT, LN_MAT_DT) SELECT 'LN-AMB', 'B-AMB ', PROD_CD, '1,000.00', "
                + "'900.00', '5.000', '12', '90.00', '01/01/2025', '01/01/2026' FROM CDW_LN_PROD LIMIT 1");

        MigrationReport report = migrationService.migrate();

        assertThat(report.table(BORROWERS).getRejected()).isEqualTo(2);
        assertThat(report.getErrors()).anyMatch(e -> e.contains("[B-AMB]") && e.contains("BORR_ID"));
        assertThat(report.getErrors()).anyMatch(e -> e.contains("[B-AMB ]") && e.contains("BORR_ID"));
        assertThat(report.getErrors()).anyMatch(e -> e.contains("LN-AMB") && e.contains("BORR_ID"));
        assertThat(borrowers.findByExternalId("B-AMB")).isEmpty();
        assertThat(accounts.count()).isEqualTo(5);
    }

    @Test
    @Transactional
    void paymentsSortByRealDateAcrossYears() {
        // As MM/DD/YYYY strings "01/15/2026" sorts before "12/15/2025"; as DATEs it is the newest.
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-2026010001', 'LN-2019-00142', '01/15/2026', '1,487.02', 'REG', 'PND')");
        migrationService.migrate();

        List<PaymentDto> result = loanService.getPaymentsByLoan("LN-2019-00142");

        assertThat(result).extracting(PaymentDto::getPaymentDate)
                .containsExactly("01/15/2026", "12/15/2025", "11/15/2025");
        assertThat(result.get(0).getStatus()).isEqualTo("Pending");
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private void assertSumsMatch(String legacyTable, String legacyColumn, String modernTable, String modernColumn) {
        BigDecimal legacy = jdbc.queryForList("SELECT " + legacyColumn + " FROM " + legacyTable, String.class).stream()
                .filter(v -> v != null && !v.isBlank())
                .map(v -> new BigDecimal(v.replace(",", "").trim()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal modern = jdbc.queryForObject(
                "SELECT COALESCE(SUM(" + modernColumn + "), 0) FROM " + modernTable, BigDecimal.class);
        assertThat(modern).as("%s.%s vs %s.%s", legacyTable, legacyColumn, modernTable, modernColumn)
                .isEqualByComparingTo(legacy);
    }
}
