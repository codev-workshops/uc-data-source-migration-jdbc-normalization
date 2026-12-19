package com.workshop.loanservice.benchmark;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Standalone in-memory H2 database holding both schemas, filled with the same synthetic
 * rows on each side. Modern rows are generated first and the legacy rows are derived from
 * them in the legacy string formats (MM/DD/YYYY dates, comma amounts, short codes), so the
 * reconciliation queries can prove both sides hold the same data.
 */
public final class BenchmarkDatabase implements AutoCloseable {

    private static final String AMOUNT = "'FM999,999,990.00'";
    private static final String WHOLE_AMOUNT = "'FM999,999,990'";
    private static final String DATE = "'MM/dd/yyyy'";

    private final Connection connection;
    private final int payments;
    private final int loans;
    private final int borrowers;

    private BenchmarkDatabase(Connection connection, int payments) {
        this.connection = connection;
        this.payments = payments;
        this.loans = Math.max(5, payments / 10);
        this.borrowers = Math.max(5, payments / 100);
    }

    public static BenchmarkDatabase create(int payments) {
        try {
            // QUERY_CACHE_SIZE=0 and per-run SQL variations keep H2 from reusing earlier results.
            Connection c = DriverManager.getConnection(
                    "jdbc:h2:mem:bench_" + UUID.randomUUID() + ";QUERY_CACHE_SIZE=0", "sa", "");
            BenchmarkDatabase db = new BenchmarkDatabase(c, payments);
            db.execute("RUNSCRIPT FROM 'classpath:schema-legacy.sql'");
            db.execute("RUNSCRIPT FROM 'classpath:schema-modern.sql'");
            db.populate();
            db.execute("ANALYZE");
            return db;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public int payments() {
        return payments;
    }

    public int loans() {
        return loans;
    }

    public int borrowers() {
        return borrowers;
    }

    public String sampleLoan() {
        return String.format("LN-%08d", loans / 2);
    }

    public String sampleBorrower() {
        return String.format("B-%07d", borrowers / 2);
    }

    /** Gives the legacy tables the same index set the modern schema has, on the matching columns. */
    public void addLegacyIndexes() {
        execute("CREATE INDEX bench_cdw_borr_email ON CDW_BORR_MSTR(BORR_EMAIL_ADDR)");
        execute("CREATE INDEX bench_cdw_borr_stat ON CDW_BORR_MSTR(BORR_STAT_CD)");
        execute("CREATE INDEX bench_cdw_ln_borr ON CDW_LN_ACCT(BORR_ID)");
        execute("CREATE INDEX bench_cdw_ln_stat ON CDW_LN_ACCT(LN_STAT_CD)");
        execute("CREATE INDEX bench_cdw_pmt_ln ON CDW_PMT_HIST(LN_ACCT_NBR)");
        execute("CREATE INDEX bench_cdw_pmt_dt ON CDW_PMT_HIST(PMT_DT)");
        execute("ANALYZE");
    }

    public void execute(String sql) {
        try (Statement s = connection.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(sql, e);
        }
    }

    /** Runs a query and returns its rows with numbers normalised so 1.50 equals 1.5. */
    public List<List<Object>> query(String sql) {
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            int columns = rs.getMetaData().getColumnCount();
            List<List<Object>> rows = new ArrayList<>();
            while (rs.next()) {
                List<Object> row = new ArrayList<>(columns);
                for (int i = 1; i <= columns; i++) {
                    Object v = rs.getObject(i);
                    if (v instanceof Number n) {
                        v = new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
                    } else if (v != null) {
                        v = v.toString();
                    }
                    row.add(v);
                }
                rows.add(row);
            }
            return rows;
        } catch (SQLException e) {
            throw new IllegalStateException(sql, e);
        }
    }

    /** Drains a query without keeping the rows. Returns the row count. */
    public int drain(String sql) {
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            int n = 0;
            int columns = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                for (int i = 1; i <= columns; i++) {
                    rs.getObject(i);
                }
                n++;
            }
            return n;
        } catch (SQLException e) {
            throw new IllegalStateException(sql, e);
        }
    }

    public String explain(String sql) {
        return query("EXPLAIN " + sql).get(0).get(0).toString();
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private void populate() {
        execute("""
                INSERT INTO loan_products (code, name, type, term_months, rate_type, min_amount, max_amount,
                                           is_active, effective_date, expiration_date) VALUES
                ('FXD30', '30-Year Fixed Rate Mortgage', 'FXD', 360, 'FIXED', 50000, 1500000, TRUE, DATE '2020-01-01', DATE '2099-12-31'),
                ('FXD15', '15-Year Fixed Rate Mortgage', 'FXD', 180, 'FIXED', 50000, 1000000, TRUE, DATE '2020-01-01', DATE '2099-12-31'),
                ('ARM51', '5/1 Adjustable Rate Mortgage', 'ARM', 360, 'VARIABLE', 75000, 1200000, TRUE, DATE '2020-01-01', DATE '2099-12-31'),
                ('FHA30', 'FHA 30-Year Fixed', 'FHA', 360, 'FIXED', 25000, 472030, TRUE, DATE '2020-01-01', DATE '2099-12-31'),
                ('VA30', 'VA 30-Year Fixed', 'VA', 360, 'FIXED', 0, 750000, TRUE, DATE '2020-01-01', DATE '2099-12-31')
                """);
        execute("""
                INSERT INTO borrowers (external_id, first_name, last_name, middle_initial, ssn_hash, date_of_birth,
                                       address_line1, address_line2, city, state, zip_code, phone, email,
                                       credit_score, employment_status, annual_income, status, created_at, updated_at)
                SELECT 'B-' || LPAD(X, 7, '0'), 'First' || X, 'Last' || MOD(X, 997),
                       CASE WHEN MOD(X, 4) = 0 THEN NULL ELSE CHAR(65 + MOD(X, 26)) END,
                       'ENC_' || X, DATEADD(DAY, MOD(X * 37, 15000), DATE '1950-01-01'),
                       X || ' Main Street', CASE WHEN MOD(X, 3) = 0 THEN 'Apt ' || MOD(X, 100) END,
                       'City' || MOD(X, 50), SUBSTRING('ILORTXCOAZ', 1 + 2 * MOD(X, 5), 2),
                       LPAD(MOD(X * 31, 99999), 5, '0'), '555-' || LPAD(MOD(X, 10000), 4, '0'),
                       'user' || X || '@example.com', 550 + MOD(X * 13, 300),
                       CASE MOD(X, 3) WHEN 0 THEN 'EMPLOYED' WHEN 1 THEN 'SELF-EMP' ELSE 'RETIRED' END,
                       40000 + MOD(X * 997, 160000),
                       CASE WHEN MOD(X, 10) = 0 THEN 'INACTIVE' ELSE 'ACTIVE' END, NULL, NULL
                FROM SYSTEM_RANGE(1, %d)
                """.formatted(borrowers));
        execute("""
                INSERT INTO loan_accounts (account_number, borrower_id, product_id, original_amount, current_balance,
                                           interest_rate, term_months, monthly_payment, origination_date, maturity_date,
                                           first_payment_date, next_payment_date, status, delinquency_days,
                                           escrow_balance, ltv_percent, property_address, property_city,
                                           property_state, property_zip, property_type, appraised_value,
                                           created_at, updated_at)
                SELECT 'LN-' || LPAD(X, 8, '0'), MOD(X - 1, %d) + 1, MOD(X - 1, 5) + 1,
                       amount, CAST(amount * 0.9 AS DECIMAL(12, 2)),
                       CAST(2.5 + MOD(X, 400) / 100.0 AS DECIMAL(5, 3)),
                       CASE WHEN MOD(X - 1, 5) = 1 THEN 180 ELSE 360 END,
                       CAST(500 + MOD(X * 31, 3000) + 0.37 AS DECIMAL(10, 2)),
                       originated, DATEADD(YEAR, 30, originated), DATEADD(MONTH, 1, originated), DATE '2026-01-01',
                       CASE MOD(X, 20) WHEN 0 THEN 'CLOSED' WHEN 1 THEN 'DEFAULT' WHEN 2 THEN 'FORBEARANCE' ELSE 'ACTIVE' END,
                       CASE WHEN MOD(X, 20) = 1 THEN 90 WHEN MOD(X, 7) = 0 THEN 15 ELSE 0 END,
                       CAST(MOD(X * 53, 8000) + 0.80 AS DECIMAL(10, 2)),
                       CAST(60 + MOD(X, 350) / 10.0 AS DECIMAL(5, 2)),
                       X || ' Property Road', 'City' || MOD(X, 50), SUBSTRING('ILORTXCOAZ', 1 + 2 * MOD(X, 5), 2),
                       LPAD(MOD(X * 17, 99999), 5, '0'),
                       CASE MOD(X, 4) WHEN 0 THEN 'Single Family' WHEN 1 THEN 'Condominium'
                                      WHEN 2 THEN 'Multi-Family' ELSE 'Townhouse' END,
                       CAST(amount * 1.25 AS DECIMAL(12, 2)), NULL, NULL
                FROM (SELECT X, CAST(50000 + MOD(X * 7919, 900000) AS DECIMAL(12, 2)) AS amount,
                             DATEADD(DAY, MOD(X * 11, 3650), DATE '2010-01-01') AS originated
                      FROM SYSTEM_RANGE(1, %d))
                ORDER BY X
                """.formatted(borrowers, loans));
        execute("""
                INSERT INTO payments (external_id, loan_account_id, payment_date, total_amount, principal_amount,
                                      interest_amount, escrow_amount, late_fee, type, status, received_date,
                                      processed_date, created_at, updated_at)
                SELECT 'PMT-' || LPAD(X, 10, '0'), MOD(X - 1, %d) + 1, paid,
                       total, principal, interest, total - principal - interest,
                       CASE WHEN MOD(X, 25) = 0 THEN 47.50 ELSE 0.00 END,
                       CASE MOD(X, 50) WHEN 0 THEN 'EXTRA' WHEN 1 THEN 'PARTIAL' WHEN 2 THEN 'PREPAYMENT' ELSE 'REGULAR' END,
                       CASE MOD(X, 40) WHEN 0 THEN 'REVERSED' WHEN 1 THEN 'NSF' WHEN 2 THEN 'PENDING' ELSE 'POSTED' END,
                       DATEADD(DAY, -1, paid), paid, NULL, NULL
                FROM (SELECT X, total, CAST(total * 0.35 AS DECIMAL(10, 2)) AS principal,
                             CAST(total * 0.5 AS DECIMAL(10, 2)) AS interest, paid
                      FROM (SELECT X, CAST(300 + MOD(X * 10007, 400000) / 100.0 AS DECIMAL(10, 2)) AS total,
                                   DATEADD(DAY, MOD(X * 7, 3650), DATE '2016-01-01') AS paid
                            FROM SYSTEM_RANGE(1, %d)))
                ORDER BY X
                """.formatted(loans, payments));

        execute("""
                INSERT INTO CDW_LN_PROD
                SELECT code, name, type, CAST(term_months AS VARCHAR), rate_type,
                       TO_CHAR(min_amount, %2$s), TO_CHAR(max_amount, %2$s),
                       CASE WHEN is_active THEN 'ACT' ELSE 'INA' END,
                       FORMATDATETIME(effective_date, %1$s), FORMATDATETIME(expiration_date, %1$s)
                FROM loan_products
                """.formatted(DATE, WHOLE_AMOUNT));
        execute("""
                INSERT INTO CDW_BORR_MSTR
                SELECT external_id, first_name, last_name, middle_initial, ssn_hash,
                       FORMATDATETIME(date_of_birth, %1$s), address_line1, address_line2, city, state, zip_code,
                       phone, email, CAST(credit_score AS VARCHAR), employment_status,
                       TO_CHAR(annual_income, %2$s), NULL, NULL,
                       CASE status WHEN 'ACTIVE' THEN 'ACT' ELSE 'INA' END, 'PRI'
                FROM borrowers
                """.formatted(DATE, WHOLE_AMOUNT));
        execute("""
                INSERT INTO CDW_LN_ACCT
                SELECT a.account_number, b.external_id, b.first_name, b.last_name, '0000', p.code,
                       TO_CHAR(a.original_amount, %2$s), TO_CHAR(a.current_balance, %2$s),
                       TO_CHAR(a.interest_rate, 'FM990.000'), CAST(a.term_months AS VARCHAR),
                       TO_CHAR(a.monthly_payment, %2$s),
                       FORMATDATETIME(a.origination_date, %1$s), FORMATDATETIME(a.maturity_date, %1$s),
                       FORMATDATETIME(a.first_payment_date, %1$s), FORMATDATETIME(a.next_payment_date, %1$s),
                       CASE a.status WHEN 'ACTIVE' THEN 'ACT' WHEN 'CLOSED' THEN 'CLO'
                                     WHEN 'DEFAULT' THEN 'DFT' ELSE 'FRB' END,
                       CAST(a.delinquency_days AS VARCHAR), TO_CHAR(a.escrow_balance, %2$s),
                       TO_CHAR(a.ltv_percent, 'FM990.00'),
                       a.property_address, a.property_city, a.property_state, a.property_zip,
                       CASE a.property_type WHEN 'Single Family' THEN 'SFR' WHEN 'Condominium' THEN 'CND'
                                            WHEN 'Multi-Family' THEN 'MFR' ELSE 'TWN' END,
                       TO_CHAR(a.appraised_value, %2$s), NULL, NULL
                FROM loan_accounts a
                JOIN borrowers b ON b.id = a.borrower_id
                JOIN loan_products p ON p.id = a.product_id
                """.formatted(DATE, AMOUNT));
        execute("""
                INSERT INTO CDW_PMT_HIST
                SELECT p.external_id, a.account_number, FORMATDATETIME(p.payment_date, %1$s),
                       TO_CHAR(p.total_amount, %2$s), TO_CHAR(p.principal_amount, %2$s),
                       TO_CHAR(p.interest_amount, %2$s), TO_CHAR(p.escrow_amount, %2$s),
                       TO_CHAR(p.late_fee, %2$s),
                       CASE p.type WHEN 'REGULAR' THEN 'REG' WHEN 'EXTRA' THEN 'EXT'
                                   WHEN 'PARTIAL' THEN 'PRT' ELSE 'PRE' END,
                       CASE p.status WHEN 'POSTED' THEN 'PST' WHEN 'REVERSED' THEN 'REV'
                                     WHEN 'NSF' THEN 'NSF' ELSE 'PND' END,
                       FORMATDATETIME(p.received_date, %1$s), FORMATDATETIME(p.processed_date, %1$s), NULL, NULL
                FROM payments p
                JOIN loan_accounts a ON a.id = p.loan_account_id
                """.formatted(DATE, AMOUNT));
    }
}
