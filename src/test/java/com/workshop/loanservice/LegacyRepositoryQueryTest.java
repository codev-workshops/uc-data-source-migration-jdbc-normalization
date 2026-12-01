package com.workshop.loanservice;

import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that queries over VARCHAR numeric/date columns compare numerically and
 * chronologically rather than lexicographically. Runs against the H2 legacy seed
 * data (in an isolated embedded H2 instance) plus edge-case rows inserted per
 * test (rolled back after each test).
 */
@DataJpaTest
class LegacyRepositoryQueryTest {

    @Autowired
    private LegacyLoanAccountRepository loanAccountRepository;

    @Autowired
    private LegacyPaymentRepository paymentRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void insertEdgeCaseRows() {
        insertAccount("LN-TEST-SMALL", "50", "99.50", "6.500");
        insertAccount("LN-TEST-THOUSAND", "1,200.00", "1,000.00", "10.000");
        insertAccount("LN-TEST-NA", "N/A", "N/A", "N/A");
        insertAccount("LN-TEST-BLANK", "", "  ", "");
        insertAccount("LN-TEST-NULL", null, null, null);

        insertPayment("PMT-TEST-1", "LN-TEST-PMT", "11/15/2025", "99.50");
        insertPayment("PMT-TEST-2", "LN-TEST-PMT", "12/01/2025", "1,000.00");
        insertPayment("PMT-TEST-3", "LN-TEST-PMT", "01/15/2026", "N/A");
        insertPayment("PMT-TEST-4", "LN-TEST-PMT", null, "");
    }

    @Test
    void balanceThresholdIsNumericNotLexicographic() {
        // Lexicographically '99.50' > '500' and '1,000.00' < '500'; numerically the reverse.
        List<String> ids = accountIds(loanAccountRepository.findByCurrentBalanceGreaterThan(new BigDecimal("500")));

        assertThat(ids).contains("LN-TEST-THOUSAND")
                .doesNotContain("LN-TEST-SMALL", "LN-TEST-NA", "LN-TEST-BLANK", "LN-TEST-NULL");
    }

    @Test
    void balanceThresholdHandlesCommaFormattedValues() {
        List<String> ids = accountIds(loanAccountRepository.findByCurrentBalanceGreaterThan(new BigDecimal("300000")));

        // Seed: '312,876.43' and '498,123.78' exceed 300,000; '271,432.56' does not.
        assertThat(ids).containsExactlyInAnyOrder("LN-2020-00398", "LN-2021-00567");
    }

    @Test
    void balanceThresholdBoundaryIsExclusive() {
        List<String> ids = accountIds(loanAccountRepository.findByCurrentBalanceGreaterThan(new BigDecimal("1000.00")));

        assertThat(ids).doesNotContain("LN-TEST-THOUSAND", "LN-TEST-SMALL");
        assertThat(ids).contains("LN-2017-00034");
    }

    @Test
    void balanceDescendingOrderIsNumericWithNonNumericLast() {
        List<String> ids = accountIds(loanAccountRepository.findAllByOrderByCurrentBalanceDesc());

        assertThat(ids).containsExactly(
                "LN-2021-00567",   // 498,123.78
                "LN-2020-00398",   // 312,876.43
                "LN-2019-00142",   // 271,432.56
                "LN-2018-00089",   // 178,234.12
                "LN-2017-00034",   // 142,567.90
                "LN-TEST-THOUSAND", // 1,000.00
                "LN-TEST-SMALL",   // 99.50
                "LN-TEST-BLANK", "LN-TEST-NA", "LN-TEST-NULL"); // non-numeric: NULLS LAST, tie-break by id
    }

    @Test
    void originalAmountThresholdIsNumeric() {
        List<String> ids = accountIds(loanAccountRepository.findByOriginalAmountGreaterThan(new BigDecimal("400000")));

        // Seed: '420,000' and '525,000'; lexicographically '50' would also pass.
        assertThat(ids).containsExactlyInAnyOrder("LN-2020-00398", "LN-2021-00567");
    }

    @Test
    void interestRateThresholdIsNumeric() {
        List<String> ids = accountIds(loanAccountRepository.findByInterestRateGreaterThan(new BigDecimal("5.000")));

        // '10.000' < '5.000' lexicographically but 10 > 5 numerically.
        assertThat(ids).containsExactlyInAnyOrder("LN-2018-00089", "LN-TEST-SMALL", "LN-TEST-THOUSAND");
    }

    @Test
    void paymentAmountThresholdIsNumericAndHandlesCommas() {
        List<String> ids = paymentIds(paymentRepository.findByTotalAmountGreaterThan(new BigDecimal("500")))
                .stream().filter(id -> id.startsWith("PMT-TEST")).toList();

        assertThat(ids).containsExactly("PMT-TEST-2");
    }

    @Test
    void paymentDateDescendingOrderIsChronologicalAcrossYearBoundary() {
        List<String> dates = paymentRepository.findByLoanAccountNumberOrderByPaymentDateDesc("LN-TEST-PMT")
                .stream().map(LegacyPayment::getPaymentDate).toList();

        // Lexicographic DESC would yield 12/01/2025, 11/15/2025, 01/15/2026.
        assertThat(dates).containsExactly("01/15/2026", "12/01/2025", "11/15/2025", null);
    }

    @Test
    void paymentDateOrderingOnSeedData() {
        List<String> dates = paymentRepository.findByLoanAccountNumberOrderByPaymentDateDesc("LN-2019-00142")
                .stream().map(LegacyPayment::getPaymentDate).toList();

        assertThat(dates).containsExactly("12/15/2025", "11/15/2025");
    }

    private void insertAccount(String id, String origAmt, String currBal, String intRate) {
        jdbc.update("INSERT INTO CDW_LN_ACCT (LN_ACCT_NBR, BORR_ID, PROD_CD, LN_ORIG_AMT, LN_CURR_BAL, LN_INT_RT, LN_STAT_CD)"
                + " VALUES (?, 'B-TEST', 'FXD30', ?, ?, ?, 'ACT')", id, origAmt, currBal, intRate);
    }

    private void insertPayment(String id, String loanId, String date, String amount) {
        jdbc.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD)"
                + " VALUES (?, ?, ?, ?, 'REG', 'PST')", id, loanId, date, amount);
    }

    private static List<String> accountIds(List<LegacyLoanAccount> accounts) {
        return accounts.stream().map(LegacyLoanAccount::getLoanAccountNumber).toList();
    }

    private static List<String> paymentIds(List<LegacyPayment> payments) {
        return payments.stream().map(LegacyPayment::getPaymentSequenceNumber).toList();
    }
}
