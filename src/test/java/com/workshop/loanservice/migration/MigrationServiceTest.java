package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.MigrationError;
import com.workshop.loanservice.entity.modern.MigrationErrorSeverity;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.LoanProductRepository;
import com.workshop.loanservice.repository.modern.MigrationErrorRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Row selection, quarantine and idempotency of {@link MigrationService} with mocked repositories. */
class MigrationServiceTest {

    private final LegacyBorrowerRepository legacyBorrowers = mock(LegacyBorrowerRepository.class);
    private final LegacyLoanProductRepository legacyProducts = mock(LegacyLoanProductRepository.class);
    private final LegacyLoanAccountRepository legacyAccounts = mock(LegacyLoanAccountRepository.class);
    private final LegacyPaymentRepository legacyPayments = mock(LegacyPaymentRepository.class);
    private final BorrowerRepository borrowers = mock(BorrowerRepository.class);
    private final LoanProductRepository products = mock(LoanProductRepository.class);
    private final LoanAccountRepository accounts = mock(LoanAccountRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final MigrationErrorRepository migrationErrors = mock(MigrationErrorRepository.class);
    private final ReconciliationService reconciliation = mock(ReconciliationService.class);
    private final PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
    private final ReconciliationReport passedReport = new ReconciliationReport("run", true, true, 0, List.of());

    private MigrationService service;

    @BeforeEach
    void setUp() {
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(borrowers.findByExternalId(anyString())).thenReturn(Optional.empty());
        when(products.findByCode(anyString())).thenReturn(Optional.empty());
        when(accounts.findByAccountNumber(anyString())).thenReturn(Optional.empty());
        when(payments.findByExternalRef(anyString())).thenReturn(Optional.empty());
        when(borrowers.save(any())).then(returnsFirstArg());
        when(products.save(any())).then(returnsFirstArg());
        when(accounts.save(any())).then(returnsFirstArg());
        when(payments.save(any())).then(returnsFirstArg());
        when(reconciliation.reconcile(anyString())).thenReturn(passedReport);

        var badDob = LegacyFixtures.borrower("B-2");
        badDob.setDateOfBirth("1985-03-12");
        when(legacyBorrowers.findAll()).thenReturn(List.of(
                LegacyFixtures.borrower("B-1"), LegacyFixtures.borrower(" B-1 "), badDob));
        when(legacyProducts.findAll()).thenReturn(List.of(LegacyFixtures.product("P1")));
        when(legacyAccounts.findAll()).thenReturn(List.of(
                LegacyFixtures.account("A1", "B-1", "P1"), LegacyFixtures.account("A2", "B-2", "P1")));
        when(legacyPayments.findAll()).thenReturn(List.of(
                LegacyFixtures.payment("PM1", "A1"), LegacyFixtures.payment("PM2", "A2")));

        service = new MigrationService(legacyBorrowers, legacyProducts, legacyAccounts, legacyPayments, borrowers,
                products, accounts, payments, migrationErrors, new LegacyToModernTransformer(LegacyFixtures.hasher()),
                reconciliation, tm, Clock.fixed(Instant.parse("2026-01-01T09:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void quarantinesDuplicatesMalformedRowsAndDependentsWithoutDroppingAnything() {
        MigrationResult result = service.migrate();

        assertThat(result.entities()).extracting(EntityCounts::targetTable, EntityCounts::legacyRows,
                        EntityCounts::migrated, EntityCounts::quarantined)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("borrowers", 3, 1, 2),
                        org.assertj.core.groups.Tuple.tuple("loan_products", 1, 1, 0),
                        org.assertj.core.groups.Tuple.tuple("loan_accounts", 2, 1, 1),
                        org.assertj.core.groups.Tuple.tuple("payments", 2, 1, 1));
        assertThat(result.issues()).extracting(MigrationIssue::message)
                .contains(MigrationService.DUPLICATE_KEY_MESSAGE)
                .anyMatch(m -> m.contains("MM/DD/YYYY"))
                .anyMatch(m -> m.contains("no migrated borrower"))
                .anyMatch(m -> m.contains("no migrated loan account"));
        assertThat(result.reconciliation()).isSameAs(passedReport);

        ArgumentCaptor<MigrationError> errors = ArgumentCaptor.forClass(MigrationError.class);
        verify(migrationErrors, atLeastOnce()).save(errors.capture());
        assertThat(errors.getAllValues()).allMatch(e -> e.getSeverity() == MigrationErrorSeverity.ERROR)
                .extracting(MigrationError::getSourceKey).containsExactlyInAnyOrder("B-1", "B-2", "A2", "PM2");
        assertThat(errors.getAllValues()).extracting(MigrationError::getRawValue).contains(" B-1 ", "1985-03-12");
    }

    @Test
    void addsMigratedHistoryEventToAccountsAndPayments() {
        service.migrate();

        ArgumentCaptor<LoanAccount> account = ArgumentCaptor.forClass(LoanAccount.class);
        verify(accounts).save(account.capture());
        assertThat(account.getValue().getStatusHistory()).hasSize(1);
        ArgumentCaptor<Payment> payment = ArgumentCaptor.forClass(Payment.class);
        verify(payments).save(payment.capture());
        assertThat(payment.getValue().getStatusHistory()).hasSize(1);
    }

    @Test
    void skipsRowsAlreadyPresentInModernSchema() {
        Borrower existing = new Borrower();
        existing.setExternalId("B-1");
        existing.setFirstName("James");
        existing.setLastName("Mitchell");
        when(borrowers.findByExternalId("B-1")).thenReturn(Optional.of(existing));

        MigrationResult result = service.migrate();

        EntityCounts borrowerCounts = result.entities().get(0);
        assertThat(borrowerCounts.alreadyPresent()).isEqualTo(1);
        assertThat(borrowerCounts.migrated()).isZero();
        verify(borrowers, never()).save(existing);
        // A1 still resolves its borrower FK to the pre-existing row.
        assertThat(result.entities().get(2).migrated()).isEqualTo(1);
    }

    @Test
    void foreignKeysToTrimmedDuplicatesResolveOnlyOnTheExactSurvivingKey() {
        when(legacyAccounts.findAll()).thenReturn(List.of(
                LegacyFixtures.account("A1", "B-1", "P1"), LegacyFixtures.account("A3", " B-1 ", "P1")));
        when(legacyPayments.findAll()).thenReturn(List.of());

        MigrationResult result = service.migrate();

        assertThat(result.entities().get(2).migrated()).isEqualTo(1);
        assertThat(result.entities().get(2).quarantined()).isEqualTo(1);
        assertThat(result.issues()).anyMatch(i -> i.sourceKey().equals("A3") && i.field().equals("BORR_ID"));
    }

    @Test
    void blankKeysAreQuarantinedNotDeduplicated() {
        when(legacyBorrowers.findAll()).thenReturn(List.of(LegacyFixtures.borrower(" "), LegacyFixtures.borrower("")));

        MigrationResult result = service.migrate();

        assertThat(result.entities().get(0).quarantined()).isEqualTo(2);
        assertThat(result.issues()).extracting(MigrationIssue::sourceKey).contains("<blank>");
    }

    @Test
    void rejectsConcurrentRuns() {
        AtomicReference<Throwable> nested = new AtomicReference<>();
        when(reconciliation.reconcile(anyString())).thenAnswer(invocation -> {
            assertThat(service.isRunning()).isTrue();
            try {
                service.migrate();
            } catch (MigrationInProgressException e) {
                nested.set(e);
            }
            return passedReport;
        });

        service.migrate();

        assertThat(nested.get()).isInstanceOf(MigrationInProgressException.class);
        assertThat(service.isRunning()).isFalse();
    }

    @Test
    void helpers() {
        assertThat(MigrationService.keyOf(null)).isEmpty();
        assertThat(MigrationService.keyOf(" B-1 ")).isEqualTo("B-1");
        assertThat(MigrationService.truncate(null, 3)).isNull();
        assertThat(MigrationService.truncate("abcdef", 3)).isEqualTo("abc");
        assertThat(MigrationService.truncate("ab", 3)).isEqualTo("ab");
    }
}
