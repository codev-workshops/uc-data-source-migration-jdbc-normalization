package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.StatusEventType;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.LoanAccountStatusHistoryRepository;
import com.workshop.loanservice.repository.modern.LoanProductRepository;
import com.workshop.loanservice.repository.modern.MigrationReportRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import com.workshop.loanservice.repository.modern.PaymentStatusHistoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.migration.run-on-startup=true")
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MigrationIntegrationTest {

    @Autowired MigrationService migrationService;
    @Autowired BorrowerRepository borrowers;
    @Autowired LoanProductRepository products;
    @Autowired LoanAccountRepository accounts;
    @Autowired PaymentRepository payments;
    @Autowired LoanAccountStatusHistoryRepository accountHistory;
    @Autowired PaymentStatusHistoryRepository paymentHistory;
    @Autowired MigrationReportRepository report;
    @Autowired @Qualifier("modernTransactionManager") PlatformTransactionManager modernTm;

    @Test
    void startupMigrationMovesAllRowsWithTypedValuesAndAuditRows() {
        assertThat(borrowers.count()).isEqualTo(5);
        assertThat(products.count()).isEqualTo(5);
        assertThat(accounts.count()).isEqualTo(5);
        assertThat(payments.count()).isEqualTo(10);
        assertThat(accountHistory.countLoanAccountsWithoutEvent(StatusEventType.MIGRATED)).isZero();
        assertThat(paymentHistory.countPaymentsWithoutEvent(StatusEventType.MIGRATED)).isZero();

        LoanAccount account = accounts.findByAccountNumberWithBorrowerAndProduct("LN-2019-00142").orElseThrow();
        assertThat(account.getOriginalAmount()).isEqualByComparingTo("285000");
        assertThat(account.getCurrentBalance()).isEqualByComparingTo("271432.56");
        assertThat(account.getOriginationDate()).isEqualTo(LocalDate.of(2019, 2, 15));
        assertThat(account.getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(account.getBorrower().getExternalId()).isEqualTo("B-10001");
        assertThat(account.getProduct().getCode()).isEqualTo("FXD30");

        Payment payment = payments.findByExternalRef("PMT-2025120001").orElseThrow();
        assertThat(payment.getTotalAmount()).isEqualByComparingTo(new BigDecimal("1487.02"));
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.POSTED);

        assertThat(borrowers.findByExternalId("B-10001").orElseThrow().getSsnHash())
                .startsWith(SsnHasher.PREFIX).doesNotContain("ENC_XXX_001");
        assertThat(report.findAll()).isNotEmpty().allMatch(e -> e.isPassed());
    }

    @Test
    void rerunSkipsExistingRowsAndStillReconciles() {
        MigrationResult result = migrationService.migrate();

        assertThat(result.reconciliation().passed()).isTrue();
        assertThat(result.reconciliation().fullMatch()).isTrue();
        assertThat(result.entities()).allMatch(c -> c.migrated() == 0 && c.alreadyPresent() == c.legacyRows());
        assertThat(payments.count()).isEqualTo(10);
    }

    @Test
    void statusChangeAppendsHistoryRow() {
        TransactionTemplate tx = new TransactionTemplate(modernTm);
        Long id = tx.execute(s -> {
            LoanAccount account = accounts.findByAccountNumber("LN-2018-00089").orElseThrow();
            account.changeStatus(LoanStatus.FORBEARANCE, LocalDateTime.of(2026, 1, 1, 0, 0));
            return account.getId();
        });

        var history = accountHistory.findByLoanAccountIdOrderByIdAsc(id);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getEventType()).isEqualTo(StatusEventType.MIGRATED);
        assertThat(history.get(1).getEventType()).isEqualTo(StatusEventType.STATUS_CHANGE);
        assertThat(history.get(1).getOldStatus()).isEqualTo("ACTIVE");
        assertThat(history.get(1).getNewStatus()).isEqualTo("FORBEARANCE");
    }
}
