package com.workshop.loanservice.persistence;

import com.workshop.loanservice.entity.BorrowerStatus;
import com.workshop.loanservice.entity.LoanStatus;
import com.workshop.loanservice.entity.PaymentStatus;
import com.workshop.loanservice.entity.PaymentType;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * DV5: the 5 closed value lists accept exactly the Java enum values (or {@code FIXED}/{@code VARIABLE});
 * the open-ended columns accept anything. Every test rolls back.
 */
@SpringBootTest(properties = "app.datasource.modern.ddl-auto=validate")
@Transactional
class CheckConstraintTest extends IsolatedDatabaseTest {

    @Autowired
    JdbcTemplate jdbc;

    private int sequence;

    @Test
    void borrowerStatus() {
        for (String value : names(BorrowerStatus.values())) {
            assertThatCode(() -> borrower(value)).as(value).doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> borrower("ACT")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void productRateType() {
        for (String value : List.of("FIXED", "VARIABLE")) {
            assertThatCode(() -> product(value, "FXD")).as(value).doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> product("HYBRID", "FXD")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void loanStatus() {
        long borrower = borrower("ACTIVE");
        long product = product("FIXED", "FXD");
        for (String value : names(LoanStatus.values())) {
            assertThatCode(() -> loan(borrower, product, value, null)).as(value).doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> loan(borrower, product, "ACT", null)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void paymentTypeAndStatus() {
        long loan = loan(borrower("ACTIVE"), product("FIXED", "FXD"), "ACTIVE", null);
        for (String type : names(PaymentType.values())) {
            assertThatCode(() -> payment(loan, type, "POSTED")).as(type).doesNotThrowAnyException();
        }
        for (String status : names(PaymentStatus.values())) {
            assertThatCode(() -> payment(loan, "REGULAR", status)).as(status).doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> payment(loan, "REG", "POSTED")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> payment(loan, "REGULAR", "PST")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void openEndedColumnsAreNotConstrained() {
        long product = product("FIXED", "ZZZ");
        long borrower = borrower("ACTIVE");
        jdbc.update("UPDATE borrowers SET employment_status = 'ANY-VALUE' WHERE id = ?", borrower);
        assertThatCode(() -> loan(borrower, product, "ACTIVE", "Any Property Type")).doesNotThrowAnyException();
    }

    private long borrower(String status) {
        String key = "B-" + (++sequence);
        jdbc.update("INSERT INTO borrowers (external_id, first_name, last_name, status) VALUES (?, 'A', 'B', ?)", key, status);
        return jdbc.queryForObject("SELECT id FROM borrowers WHERE external_id = ?", Long.class, key);
    }

    private long product(String rateType, String type) {
        String key = "P" + (++sequence);
        jdbc.update("INSERT INTO loan_products (code, name, type, term_months, rate_type) VALUES (?, 'N', ?, 360, ?)",
                key, type, rateType);
        return jdbc.queryForObject("SELECT id FROM loan_products WHERE code = ?", Long.class, key);
    }

    private long loan(long borrower, long product, String status, String propertyType) {
        String key = "LN-" + (++sequence);
        jdbc.update("INSERT INTO loan_accounts (account_number, borrower_id, product_id, original_amount, current_balance,"
                + " interest_rate, term_months, monthly_payment, origination_date, maturity_date, status, property_type)"
                + " VALUES (?, ?, ?, 1, 1, 1, 360, 1, DATE '2020-01-01', DATE '2050-01-01', ?, ?)",
                key, borrower, product, status, propertyType);
        return jdbc.queryForObject("SELECT id FROM loan_accounts WHERE account_number = ?", Long.class, key);
    }

    private void payment(long loan, String type, String status) {
        jdbc.update("INSERT INTO payments (loan_account_id, payment_id, payment_date, total_amount, type, status)"
                + " VALUES (?, ?, DATE '2025-01-01', 1, ?, ?)", loan, "PMT-" + (++sequence), type, status);
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
