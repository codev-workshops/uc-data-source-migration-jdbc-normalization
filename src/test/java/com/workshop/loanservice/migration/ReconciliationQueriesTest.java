package com.workshop.loanservice.migration;

import com.workshop.loanservice.migration.ReconciliationScript.Block;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Runs every block of reconciliation/reconciliation.sql against the migrated database.
 *
 * CHECK blocks must return no rows. Each mutation test changes the data in a way the
 * migration could get wrong and asserts that the right check reports it; the tests are
 * {@link Transactional} so every change is rolled back.
 */
@SpringBootTest
class ReconciliationQueriesTest {

    private static final Map<String, Block> BLOCKS = ReconciliationScript.load();

    @Autowired
    private JdbcTemplate jdbc;

    static Stream<String> checkIds() {
        return BLOCKS.values().stream().filter(Block::isCheck).map(Block::id);
    }

    @Test
    void scriptContainsEveryPlannedBlock() {
        assertThat(BLOCKS.keySet()).containsExactly(
                "C1_row_counts", "C1_row_count_mismatch",
                "C2_missing_or_extra_rows",
                "C3_borrowers_columns", "C3_loan_products_columns",
                "C3_loan_accounts_columns", "C3_payments_columns",
                "C4_amount_totals", "C4_amount_total_mismatch", "C4_payments_per_loan_mismatch",
                "C5_foreign_key_mismatch",
                "C6_payment_total_rules",
                "C7_payment_components_differ", "C7_denormalized_name_drift",
                "C7_legacy_values_migration_would_reject");
    }

    @ParameterizedTest(name = "{0} returns no rows")
    @MethodSource("checkIds")
    void checkPassesOnMigratedData(String id) {
        assertThat(run(id)).isEmpty();
    }

    @Test
    void rowCountSummaryShowsExactCounts() {
        assertThat(run("C1_row_counts"))
                .extracting(r -> r.get("MODERN_TABLE"), r -> r.get("LEGACY_ROWS"), r -> r.get("MODERN_ROWS"),
                        r -> r.get("DIFFERENCE"))
                .containsExactly(
                        tuple("borrowers", 5L, 5L, 0L),
                        tuple("loan_accounts", 5L, 5L, 0L),
                        tuple("loan_products", 5L, 5L, 0L),
                        tuple("payments", 10L, 10L, 0L));
    }

    @Test
    void amountTotalsSummaryMatchesEverywhere() {
        List<Map<String, Object>> rows = run("C4_amount_totals");
        assertThat(rows).hasSize(13);
        assertThat(rows).allSatisfy(r -> assertThat(decimal(r, "DIFFERENCE")).isZero());
        Map<String, Object> paymentTotal = rows.stream()
                .filter(r -> r.get("MODERN_COLUMN").equals("total_amount"))
                .findFirst().orElseThrow();
        assertThat(decimal(paymentTotal, "MODERN_SUM")).isEqualByComparingTo("17536.42");
    }

    @Test
    void componentMismatchInfoListsOnlyTheKnownLegacyPayments() {
        assertThat(run("C7_payment_components_differ"))
                .extracting(r -> r.get("ACCOUNT_NUMBER"), r -> r.get("PAYMENT_ID"),
                        r -> decimal(r, "DIFFERENCE").stripTrailingZeros().toPlainString())
                .containsExactly(
                        tuple("LN-2019-00142", "PMT-2025110001", "-400"),
                        tuple("LN-2019-00142", "PMT-2025120001", "-400"));
    }

    @Test
    void otherInfoBlocksAreEmptyOnSeedData() {
        assertThat(run("C7_denormalized_name_drift")).isEmpty();
        assertThat(run("C7_legacy_values_migration_would_reject")).isEmpty();
    }

    @Test
    @Transactional
    void changedModernAmountIsReported() {
        jdbc.update("UPDATE payments SET total_amount = total_amount + 0.01 WHERE external_id = 'PMT-2025120003'");

        assertThat(run("C3_payments_columns"))
                .extracting(r -> r.get("NATURAL_KEY"), r -> r.get("MODERN_COLUMN"))
                .containsExactly(tuple("PMT-2025120003", "total_amount"));
        assertThat(run("C4_amount_total_mismatch"))
                .extracting(r -> r.get("MODERN_COLUMN")).containsExactly("total_amount");
        assertThat(run("C4_payments_per_loan_mismatch"))
                .extracting(r -> r.get("ACCOUNT_NUMBER")).containsExactly("LN-2018-00089");
    }

    @Test
    @Transactional
    void paymentOnWrongLoanIsReported() {
        jdbc.update("UPDATE payments SET loan_account_id = "
                + "(SELECT id FROM loan_accounts WHERE account_number = 'LN-2020-00398') "
                + "WHERE external_id = 'PMT-2025120003'");

        assertThat(run("C5_foreign_key_mismatch"))
                .extracting(r -> r.get("NATURAL_KEY"), r -> r.get("LEGACY_PARENT"), r -> r.get("MODERN_PARENT"))
                .containsExactly(tuple("PMT-2025120003", "LN-2018-00089", "LN-2020-00398"));
        assertThat(run("C4_payments_per_loan_mismatch"))
                .extracting(r -> r.get("ACCOUNT_NUMBER")).containsExactly("LN-2018-00089", "LN-2020-00398");
        assertThat(run("C4_amount_total_mismatch")).isEmpty();
    }

    @Test
    @Transactional
    void missingAndExtraRowsAreReported() {
        jdbc.update("DELETE FROM payments WHERE external_id = 'PMT-2025110005'");
        jdbc.update("INSERT INTO borrowers (external_id, first_name, last_name) VALUES ('B-EXTRA', 'Extra', 'Row')");

        assertThat(run("C2_missing_or_extra_rows"))
                .extracting(r -> r.get("MODERN_TABLE"), r -> r.get("NATURAL_KEY"), r -> r.get("PROBLEM"))
                .containsExactly(
                        tuple("borrowers", "B-EXTRA", "extra in modern (no legacy row)"),
                        tuple("payments", "PMT-2025110005", "missing in modern"));
        assertThat(run("C1_row_count_mismatch"))
                .extracting(r -> r.get("MODERN_TABLE")).containsExactly("borrowers", "payments");
    }

    @Test
    @Transactional
    void recalculatedTotalIsReported() {
        jdbc.update("UPDATE payments SET total_amount = principal_amount + interest_amount + escrow_amount "
                + "WHERE external_id = 'PMT-2025120001'");

        assertThat(run("C6_payment_total_rules"))
                .extracting(r -> r.get("PAYMENT_ID"), r -> r.get("PROBLEM"))
                .containsExactly(tuple("PMT-2025120001", "total_amount recalculated from components"));
    }

    @Test
    @Transactional
    void lateFeeAddedToTotalIsReported() {
        jdbc.update("UPDATE payments SET total_amount = total_amount + late_fee WHERE external_id = 'PMT-2025110003'");

        assertThat(run("C6_payment_total_rules"))
                .extracting(r -> r.get("PAYMENT_ID"), r -> r.get("PROBLEM"))
                .containsExactly(tuple("PMT-2025110003", "late fee added to total_amount"));
    }

    @Test
    @Transactional
    void changedCodeAndDateAreReportedPerColumn() {
        jdbc.update("UPDATE loan_accounts SET status = 'CLOSED', origination_date = DATE '2019-02-16' "
                + "WHERE account_number = 'LN-2019-00142'");

        assertThat(run("C3_loan_accounts_columns"))
                .extracting(r -> r.get("MODERN_COLUMN"), r -> r.get("LEGACY_VALUE"), r -> r.get("MODERN_VALUE"))
                .containsExactly(
                        tuple("origination_date", "2019-02-15", "2019-02-16"),
                        tuple("status", "ACTIVE", "CLOSED"));
    }

    @Test
    @Transactional
    void legacyDataProblemsAreReported() {
        jdbc.update("UPDATE CDW_PMT_HIST SET PMT_AMT = '1,48.702' WHERE PMT_SEQ_NBR = 'PMT-2025120005'");
        jdbc.update("UPDATE CDW_LN_ACCT SET BORR_LST_NM = 'Mitchel' WHERE LN_ACCT_NBR = 'LN-2019-00142'");
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-ORPHAN', 'LN-MISSING', '2025-12-01', '100.00', 'REG', 'PST')");

        assertThat(run("C7_legacy_values_migration_would_reject"))
                .extracting(r -> r.get("LEGACY_KEY"), r -> r.get("LEGACY_COLUMN"), r -> r.get("REASON"))
                .containsExactly(
                        tuple("PMT-2025120005", "PMT_AMT", "not a valid amount"),
                        tuple("PMT-ORPHAN", "LN_ACCT_NBR", "no such loan in CDW_LN_ACCT"),
                        tuple("PMT-ORPHAN", "PMT_DT", "not a MM/DD/YYYY date"));
        assertThat(run("C7_denormalized_name_drift"))
                .extracting(r -> r.get("ACCOUNT_NUMBER"), r -> r.get("LOAN_LAST_NAME"), r -> r.get("BORROWER_LAST_NAME"))
                .containsExactly(tuple("LN-2019-00142", "Mitchel", "Mitchell"));
    }

    private List<Map<String, Object>> run(String id) {
        return jdbc.queryForList(BLOCKS.get(id).sql());
    }

    private static BigDecimal decimal(Map<String, Object> row, String column) {
        return new BigDecimal(row.get(column).toString());
    }
}
