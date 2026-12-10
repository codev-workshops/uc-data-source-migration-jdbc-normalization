package com.workshop.loanservice.migration;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Reconciles legacy and modern tables after a migration: row counts, amount totals
 * (legacy strings parsed the same way as the migration) and foreign-key integrity.
 */
@Component
public class MigrationValidator {

    private record CountCheck(String legacyTable, String modernTable) { }

    private record AmountCheck(String legacyTable, String legacyColumn, String modernTable, String modernColumn) { }

    private static final List<CountCheck> COUNT_CHECKS = List.of(
            new CountCheck("CDW_BORR_MSTR", "borrowers"),
            new CountCheck("CDW_LN_PROD", "loan_products"),
            new CountCheck("CDW_LN_ACCT", "loan_accounts"),
            new CountCheck("CDW_PMT_HIST", "payments"));

    private static final List<AmountCheck> AMOUNT_CHECKS = List.of(
            new AmountCheck("CDW_BORR_MSTR", "BORR_ANN_INCM", "borrowers", "annual_income"),
            new AmountCheck("CDW_LN_ACCT", "LN_ORIG_AMT", "loan_accounts", "original_amount"),
            new AmountCheck("CDW_LN_ACCT", "LN_CURR_BAL", "loan_accounts", "current_balance"),
            new AmountCheck("CDW_LN_ACCT", "LN_PMT_AMT", "loan_accounts", "monthly_payment"),
            new AmountCheck("CDW_PMT_HIST", "PMT_AMT", "payments", "total_amount"),
            new AmountCheck("CDW_PMT_HIST", "PMT_PRIN_AMT", "payments", "principal_amount"),
            new AmountCheck("CDW_PMT_HIST", "PMT_INT_AMT", "payments", "interest_amount"),
            new AmountCheck("CDW_PMT_HIST", "PMT_ESCROW_AMT", "payments", "escrow_amount"),
            new AmountCheck("CDW_PMT_HIST", "PMT_LATE_FEE", "payments", "late_fee"),
            new AmountCheck("CDW_LN_ACCT", "LN_INT_RT", "loan_accounts", "interest_rate"),
            new AmountCheck("CDW_LN_ACCT", "LN_ESCROW_BAL", "loan_accounts", "escrow_balance"),
            new AmountCheck("CDW_LN_ACCT", "LN_LTV_PCT", "loan_accounts", "ltv_percent"),
            new AmountCheck("CDW_LN_ACCT", "PROP_APRS_VAL", "loan_accounts", "appraised_value"),
            new AmountCheck("CDW_LN_PROD", "PROD_MIN_AMT", "loan_products", "min_amount"),
            new AmountCheck("CDW_LN_PROD", "PROD_MAX_AMT", "loan_products", "max_amount"));

    private final JdbcTemplate jdbcTemplate;

    public MigrationValidator(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * @return human-readable discrepancies; empty when legacy and modern data reconcile.
     */
    public List<String> validate() {
        List<String> problems = new ArrayList<>();
        for (CountCheck c : COUNT_CHECKS) {
            long legacy = count(c.legacyTable());
            long modern = count(c.modernTable());
            if (legacy != modern) {
                problems.add("Row count mismatch " + c.legacyTable() + "=" + legacy + " vs " + c.modernTable() + "=" + modern);
            }
        }
        for (AmountCheck c : AMOUNT_CHECKS) {
            BigDecimal legacy = BigDecimal.ZERO;
            for (String raw : jdbcTemplate.queryForList(
                    "SELECT " + c.legacyColumn() + " FROM " + c.legacyTable(), String.class)) {
                try {
                    BigDecimal v = LegacyValueParser.amount(c.legacyColumn(), raw);
                    if (v != null) legacy = legacy.add(v);
                } catch (IllegalArgumentException e) {
                    problems.add("Unparseable legacy value: " + e.getMessage());
                }
            }
            BigDecimal modern = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(" + c.modernColumn() + "), 0) FROM " + c.modernTable(), BigDecimal.class);
            if (modern == null || legacy.compareTo(modern) != 0) {
                problems.add("Amount total mismatch " + c.legacyTable() + "." + c.legacyColumn() + "=" + legacy
                        + " vs " + c.modernTable() + "." + c.modernColumn() + "=" + modern);
            }
        }
        long orphanAccounts = countWhere("SELECT COUNT(*) FROM CDW_LN_ACCT l LEFT JOIN loan_accounts a "
                + "ON a.account_number = TRIM(l.LN_ACCT_NBR) LEFT JOIN borrowers b ON b.id = a.borrower_id "
                + "WHERE b.external_id IS NULL OR b.external_id <> TRIM(l.BORR_ID)");
        if (orphanAccounts > 0) {
            problems.add(orphanAccounts + " loan account(s) not linked to their legacy borrower");
        }
        long orphanPayments = countWhere("SELECT COUNT(*) FROM CDW_PMT_HIST l LEFT JOIN payments p "
                + "ON p.external_id = TRIM(l.PMT_SEQ_NBR) LEFT JOIN loan_accounts a ON a.id = p.loan_account_id "
                + "WHERE a.account_number IS NULL OR a.account_number <> TRIM(l.LN_ACCT_NBR)");
        if (orphanPayments > 0) {
            problems.add(orphanPayments + " payment(s) not linked to their legacy loan account");
        }
        return problems;
    }

    private long count(String table) {
        return countWhere("SELECT COUNT(*) FROM " + table);
    }

    private long countWhere(String sql) {
        Long n = jdbcTemplate.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }
}
