package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static com.workshop.loanservice.migration.DataMigrationService.BORROWERS;
import static com.workshop.loanservice.migration.DataMigrationService.LOAN_ACCOUNTS;
import static com.workshop.loanservice.migration.DataMigrationService.LOAN_PRODUCTS;
import static com.workshop.loanservice.migration.DataMigrationService.PAYMENTS;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The startup runner has already migrated the seed data when the context loads.
 */
@SpringBootTest
@Transactional
class DataMigrationServiceTest {

    @Autowired DataMigrationService migrationService;
    @Autowired MigrationValidator validator;
    @Autowired BorrowerRepository borrowerRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired LoanAccountRepository loanAccountRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void migratesAllSeedRows() {
        assertThat(borrowerRepository.count()).isEqualTo(5);
        assertThat(loanProductRepository.count()).isEqualTo(5);
        assertThat(loanAccountRepository.count()).isEqualTo(5);
        assertThat(paymentRepository.count()).isEqualTo(10);
        assertThat(validator.validate()).isEmpty();
    }

    @Test
    void appliesTypeConversions() {
        Borrower b = borrowerRepository.findByExternalId("B-10001").orElseThrow();
        assertThat(b.getDateOfBirth()).isEqualTo(LocalDate.of(1978, 3, 15));
        assertThat(b.getAnnualIncome()).isEqualByComparingTo("92500");
        assertThat(b.getCreditScore()).isEqualTo(745);
        assertThat(b.getStatus()).isEqualTo("ACTIVE");
        assertThat(b.getCreatedAt()).isEqualTo(LocalDateTime.of(2019, 1, 15, 0, 0));
        assertThat(borrowerRepository.findByExternalId("B-10005").orElseThrow().getMiddleInitial()).isNull();

        LoanProduct p = loanProductRepository.findByCode("FHA30").orElseThrow();
        assertThat(p.getMaxAmount()).isEqualByComparingTo("472030");
        assertThat(p.getTermMonths()).isEqualTo(360);
        assertThat(p.getActive()).isTrue();
        assertThat(p.getExpirationDate()).isEqualTo(LocalDate.of(2099, 12, 31));
    }

    @Test
    void resolvesForeignKeys() {
        LoanAccount a = loanAccountRepository.findByAccountNumber("LN-2020-00398").orElseThrow();
        assertThat(a.getBorrower().getExternalId()).isEqualTo("B-10002");
        assertThat(a.getProduct().getCode()).isEqualTo("FXD15");
        assertThat(a.getCurrentBalance()).isEqualByComparingTo("312876.43");
        assertThat(a.getInterestRate()).isEqualByComparingTo("3.125");
        assertThat(a.getStatus()).isEqualTo("ACTIVE");
        assertThat(a.getPropertyType()).isEqualTo("Condominium");
        assertThat(a.getOriginationDate()).isEqualTo(LocalDate.of(2020, 4, 1));

        assertThat(paymentRepository.findByLoanAccountAccountNumberOrderByPaymentDateDescIdAsc("LN-2018-00089"))
                .extracting(Payment::getExternalId, Payment::getType, Payment::getStatus)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("PMT-2025120003", "REGULAR", "POSTED"),
                        org.assertj.core.groups.Tuple.tuple("PMT-2025110003", "REGULAR", "POSTED"));
    }

    @Test
    void rerunSkipsAlreadyMigratedRows() {
        MigrationReport report = migrationService.migrate();
        assertThat(report.hasErrors()).isFalse();
        assertThat(report.get(BORROWERS).getSkippedDuplicates()).isEqualTo(5);
        assertThat(report.get(LOAN_PRODUCTS).getSkippedDuplicates()).isEqualTo(5);
        assertThat(report.get(LOAN_ACCOUNTS).getSkippedDuplicates()).isEqualTo(5);
        assertThat(report.get(PAYMENTS).getSkippedDuplicates()).isEqualTo(10);
        assertThat(paymentRepository.count()).isEqualTo(10);
    }

    @Test
    void reportsMalformedAndUnresolvableRows() {
        jdbcTemplate.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_DOB_DT, BORR_STAT_CD) "
                + "VALUES ('B-BAD', 'Bad', 'Date', '1990-01-01', 'ACT')");
        jdbcTemplate.update("INSERT INTO CDW_PMT_HIST (PMT_SEQ_NBR, LN_ACCT_NBR, PMT_DT, PMT_AMT, PMT_TYP_CD, PMT_STAT_CD) "
                + "VALUES ('PMT-ORPHAN', 'LN-MISSING', '12/01/2025', '10.00', 'REG', 'PST')");

        MigrationReport report = migrationService.migrate();

        assertThat(report.get(BORROWERS).getFailed()).isEqualTo(1);
        assertThat(report.get(BORROWERS).getErrors().get(0)).contains("B-BAD", "BORR_DOB_DT");
        assertThat(report.get(PAYMENTS).getFailed()).isEqualTo(1);
        assertThat(report.get(PAYMENTS).getErrors().get(0)).contains("LN-MISSING");
        assertThat(borrowerRepository.existsByExternalId("B-BAD")).isFalse();
        assertThat(validator.validate()).anyMatch(p -> p.contains("Row count mismatch CDW_BORR_MSTR"));
    }

    @Test
    void trimsPaddedBusinessKeysConsistently() {
        String productCode = jdbcTemplate.queryForObject("SELECT PROD_CD FROM CDW_LN_PROD LIMIT 1", String.class);
        jdbcTemplate.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_STAT_CD) "
                + "VALUES ('B-PAD ', 'Pad', 'Ded', 'ACT')");
        jdbcTemplate.update("INSERT INTO CDW_LN_ACCT (LN_ACCT_NBR, BORR_ID, PROD_CD, LN_ORIG_AMT, LN_CURR_BAL, LN_INT_RT, "
                + "LN_TERM_MOS, LN_PMT_AMT, LN_ORIG_DT, LN_MAT_DT, LN_STAT_CD) VALUES ('LN-PAD ', 'B-PAD ', ?, "
                + "'1,000.00', '900.00', '5.000', '12', '90.00', '01/01/2025', '01/01/2026', 'ACT')", productCode);

        MigrationReport report = migrationService.migrate();

        assertThat(report.hasErrors()).isFalse();
        LoanAccount account = loanAccountRepository.findByAccountNumber("LN-PAD").orElseThrow();
        assertThat(account.getBorrower().getExternalId()).isEqualTo("B-PAD");
        assertThat(validator.validate()).isEmpty();
    }

    @Test
    void validatorReportsUnparseableAmountsInsteadOfThrowing() {
        jdbcTemplate.update("INSERT INTO CDW_BORR_MSTR (BORR_ID, BORR_FST_NM, BORR_LST_NM, BORR_ANN_INCM, BORR_STAT_CD) "
                + "VALUES ('B-AMT', 'Bad', 'Amount', 'abc', 'ACT')");
        migrationService.migrate();

        assertThat(validator.validate()).anyMatch(p -> p.contains("Unparseable legacy value") && p.contains("BORR_ANN_INCM"));
    }
}
