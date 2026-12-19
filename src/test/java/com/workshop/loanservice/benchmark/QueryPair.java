package com.workshop.loanservice.benchmark;

import java.util.List;

/**
 * The same question asked of each schema. Both queries return the same typed answer;
 * the legacy one has to convert strings to get there. Every query contains one
 * {@code WHERE /*V*&#47;} marker that {@link #legacy(int)} and {@link #modern(int)} turn into a
 * no-op predicate, so each benchmark run sends new SQL text and H2 cannot reuse a cached result.
 */
public record QueryPair(String name, String description, String legacySql, String modernSql) {

    static final String VARY = "/*V*/";

    public String legacy(int run) {
        return vary(legacySql, run);
    }

    public String modern(int run) {
        return vary(modernSql, run);
    }

    public String legacy() {
        return legacySql.replace(VARY, "");
    }

    public String modern() {
        return modernSql.replace(VARY, "");
    }

    private static String vary(String sql, int run) {
        return sql.replace(VARY, (run + 1) + " > 0 AND ");
    }

    /** The benchmark query set, parameterised with sample keys from {@code db}. */
    public static List<QueryPair> all(BenchmarkDatabase db) {
        String loan = db.sampleLoan();
        String borrower = db.sampleBorrower();
        String legacyDate = "CAST(PARSEDATETIME(p.PMT_DT, 'MM/dd/yyyy') AS DATE)";
        String legacyAmount = "CAST(REPLACE(p.PMT_AMT, ',', '') AS DECIMAL(10, 2))";
        return List.of(
                new QueryPair("loan_payments", "One loan's payments, newest first",
                        "SELECT p.PMT_SEQ_NBR, " + legacyDate + " AS payment_date, " + legacyAmount + " AS total_amount "
                                + "FROM CDW_PMT_HIST p WHERE /*V*/ p.LN_ACCT_NBR = '" + loan + "' "
                                + "ORDER BY payment_date DESC, p.PMT_SEQ_NBR DESC",
                        "SELECT p.external_id, p.payment_date, p.total_amount "
                                + "FROM payments p JOIN loan_accounts a ON a.id = p.loan_account_id "
                                + "WHERE /*V*/ a.account_number = '" + loan + "' "
                                + "ORDER BY p.payment_date DESC, p.external_id DESC"),
                new QueryPair("payments_in_2025", "Count and sum of payments dated in 2025",
                        "SELECT COUNT(*), SUM(" + legacyAmount + ") FROM CDW_PMT_HIST p "
                                + "WHERE /*V*/ " + legacyDate + " BETWEEN DATE '2025-01-01' AND DATE '2025-12-31'",
                        "SELECT COUNT(*), SUM(p.total_amount) FROM payments p "
                                + "WHERE /*V*/ p.payment_date BETWEEN DATE '2025-01-01' AND DATE '2025-12-31'"),
                new QueryPair("sum_all_payments", "Sum of every payment total and late fee",
                        "SELECT SUM(" + legacyAmount + "), SUM(CAST(REPLACE(p.PMT_LATE_FEE, ',', '') AS DECIMAL(10, 2))) "
                                + "FROM CDW_PMT_HIST p WHERE /*V*/ TRUE",
                        "SELECT SUM(p.total_amount), SUM(p.late_fee) FROM payments p WHERE /*V*/ TRUE"),
                new QueryPair("payments_over_1000", "Count of payments above 1,000",
                        "SELECT COUNT(*) FROM CDW_PMT_HIST p WHERE /*V*/ " + legacyAmount + " > 1000",
                        "SELECT COUNT(*) FROM payments p WHERE /*V*/ p.total_amount > 1000"),
                new QueryPair("latest_20_payments", "The 20 most recent payments",
                        "SELECT p.PMT_SEQ_NBR, " + legacyDate + " AS payment_date FROM CDW_PMT_HIST p WHERE /*V*/ TRUE "
                                + "ORDER BY payment_date DESC, p.PMT_SEQ_NBR DESC LIMIT 20",
                        "SELECT p.external_id, p.payment_date FROM payments p WHERE /*V*/ TRUE "
                                + "ORDER BY p.payment_date DESC, p.external_id DESC LIMIT 20"),
                new QueryPair("borrower_with_loans", "One borrower and their loans (join)",
                        "SELECT b.BORR_ID, b.BORR_FST_NM, b.BORR_LST_NM, a.LN_ACCT_NBR, "
                                + "CAST(REPLACE(a.LN_CURR_BAL, ',', '') AS DECIMAL(12, 2)) "
                                + "FROM CDW_BORR_MSTR b JOIN CDW_LN_ACCT a ON a.BORR_ID = b.BORR_ID "
                                + "WHERE /*V*/ b.BORR_ID = '" + borrower + "' ORDER BY a.LN_ACCT_NBR",
                        "SELECT b.external_id, b.first_name, b.last_name, a.account_number, a.current_balance "
                                + "FROM borrowers b JOIN loan_accounts a ON a.borrower_id = b.id "
                                + "WHERE /*V*/ b.external_id = '" + borrower + "' ORDER BY a.account_number"),
                new QueryPair("top_10_active_loans_by_paid", "Active loans with the most paid (join + group)",
                        "SELECT a.LN_ACCT_NBR, COUNT(*), SUM(" + legacyAmount + ") AS paid "
                                + "FROM CDW_PMT_HIST p JOIN CDW_LN_ACCT a ON a.LN_ACCT_NBR = p.LN_ACCT_NBR "
                                + "WHERE /*V*/ a.LN_STAT_CD = 'ACT' GROUP BY a.LN_ACCT_NBR ORDER BY paid DESC, 1 LIMIT 10",
                        "SELECT a.account_number, COUNT(*), SUM(p.total_amount) AS paid "
                                + "FROM payments p JOIN loan_accounts a ON a.id = p.loan_account_id "
                                + "WHERE /*V*/ a.status = 'ACTIVE' GROUP BY a.account_number ORDER BY paid DESC, 1 LIMIT 10"),
                new QueryPair("delinquent_active_loans", "Active loans 15+ days delinquent",
                        "SELECT COUNT(*) FROM CDW_LN_ACCT a "
                                + "WHERE /*V*/ a.LN_STAT_CD = 'ACT' AND CAST(a.LN_DLQ_DAYS AS INTEGER) >= 15",
                        "SELECT COUNT(*) FROM loan_accounts a WHERE /*V*/ a.status = 'ACTIVE' AND a.delinquency_days >= 15"));
    }
}
