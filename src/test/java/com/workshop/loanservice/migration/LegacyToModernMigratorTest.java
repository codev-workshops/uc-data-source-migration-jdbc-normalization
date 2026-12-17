package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.BorrowerStatus;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.LoanProduct;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.LoanProductRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the startup migration of the seed data: row counts, typed values and foreign keys.
 */
@SpringBootTest
class LegacyToModernMigratorTest {

    @Autowired private LegacyToModernMigrator migrator;
    @Autowired private BorrowerRepository borrowerRepository;
    @Autowired private LoanProductRepository loanProductRepository;
    @Autowired private LoanAccountRepository loanAccountRepository;
    @Autowired private PaymentRepository paymentRepository;

    @Test
    void seedDataIsFullyMigratedAndReconciles() {
        assertThat(borrowerRepository.count()).isEqualTo(5);
        assertThat(loanProductRepository.count()).isEqualTo(5);
        assertThat(loanAccountRepository.count()).isEqualTo(5);
        assertThat(paymentRepository.count()).isEqualTo(10);
    }

    @Test
    void rerunIsIdempotent() {
        MigrationReport report = migrator.migrate();

        assertThat(report.isValid()).as(report.toString()).isTrue();
        assertThat(report.getTable("borrowers").getSkippedDuplicates()).isEqualTo(5);
        assertThat(report.getTable("loan_products").getSkippedDuplicates()).isEqualTo(5);
        assertThat(report.getTable("loan_accounts").getSkippedDuplicates()).isEqualTo(5);
        assertThat(report.getTable("payments").getSkippedDuplicates()).isEqualTo(10);
        report.getTables().values().forEach(t -> assertThat(t.getMigrated()).isZero());
        assertThat(paymentRepository.count()).isEqualTo(10);
    }

    @Test
    void borrowerValuesAreTyped() {
        Borrower borrower = borrowerRepository.findByExternalId("B-10001").orElseThrow();

        assertThat(borrower.getDateOfBirth()).isEqualTo(LocalDate.of(1978, 3, 15));
        assertThat(borrower.getAnnualIncome()).isEqualByComparingTo("92500");
        assertThat(borrower.getCreditScore()).isEqualTo(745);
        assertThat(borrower.getStatus()).isEqualTo(BorrowerStatus.ACTIVE);
        assertThat(borrower.getCreatedAt()).isEqualTo(LocalDateTime.of(2019, 1, 15, 0, 0));
        assertThat(borrowerRepository.findByExternalId("B-10005").orElseThrow().getMiddleInitial()).isNull();
    }

    @Test
    void productValuesAreTyped() {
        LoanProduct product = loanProductRepository.findByCode("FXD30").orElseThrow();

        assertThat(product.getTermMonths()).isEqualTo(360);
        assertThat(product.getMaxAmount()).isEqualByComparingTo("1500000");
        assertThat(product.getActive()).isTrue();
        assertThat(product.getExpirationDate()).isEqualTo(LocalDate.of(2099, 12, 31));
    }

    @Test
    @Transactional
    void loanAccountResolvesForeignKeys() {
        LoanAccount account = loanAccountRepository.findByAccountNumber("LN-2018-00089").orElseThrow();

        assertThat(account.getBorrower().getExternalId()).isEqualTo("B-10003");
        assertThat(account.getProduct().getCode()).isEqualTo("ARM51");
        assertThat(account.getCurrentBalance()).isEqualByComparingTo("178234.12");
        assertThat(account.getInterestRate()).isEqualByComparingTo("5.250");
        assertThat(account.getDelinquencyDays()).isEqualTo(15);
        assertThat(account.getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(account.getPropertyType()).isEqualTo("Single Family Residence");
    }

    @Test
    void paymentResolvesForeignKeyAndCodes() {
        Payment payment = paymentRepository.findByLoanAccountAccountNumberOrderByPaymentDateDesc("LN-2018-00089")
                .get(1);

        assertThat(payment.getExternalId()).isEqualTo("PMT-2025110003");
        assertThat(payment.getLoanAccount().getAccountNumber()).isEqualTo("LN-2018-00089");
        assertThat(payment.getLateFee()).isEqualByComparingTo(new BigDecimal("47.50"));
        assertThat(payment.getType()).isEqualTo(PaymentType.REGULAR);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.POSTED);
    }
}
