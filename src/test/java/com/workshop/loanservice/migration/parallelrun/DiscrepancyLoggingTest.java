package com.workshop.loanservice.migration.parallelrun;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.migration.MigrationModeServer;
import com.workshop.loanservice.service.LoanOperations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** R3 at unit level: what is returned, what is compared, what is logged, and that one call uses one route. */
class DiscrepancyLoggingTest {

    final MigrationRouteHolder routes = new MigrationRouteHolder(MigrationRoute.BOTH_RETURN_LEGACY);
    final ParallelRunMetrics metrics = new ParallelRunMetrics();
    final Fake legacy = new Fake();
    final Fake modern = new Fake();
    ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void watch() {
        logs = MigrationModeServer.watchDiscrepancies();
    }

    @AfterEach
    void unwatch() {
        MigrationModeServer.stop(logs, Level.ERROR);
    }

    MigrationLoanService service(boolean check) {
        return new MigrationLoanService(legacy, modern, routes, new ParallelRunComparator(new ObjectMapper()), metrics, check);
    }

    List<String> errors() {
        return logs.list.stream().filter(e -> e.getLevel() == Level.ERROR).map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void eachRouteCallsAndReturnsTheRightSide() {
        legacy.loan = () -> loan("100", "Active");
        modern.loan = () -> loan("100.00", "Active");
        for (MigrationRoute route : MigrationRoute.values()) {
            routes.set(route);
            legacy.calls.set(0);
            modern.calls.set(0);
            LoanSummaryDto result = service(true).getLoanById("L1");
            assertThat(legacy.calls.get()).as(route + " legacy calls").isEqualTo(route.callLegacy() ? 1 : 0);
            assertThat(modern.calls.get()).as(route + " modern calls").isEqualTo(route.callModern() ? 1 : 0);
            assertThat(result.getOriginalAmount().toPlainString())
                    .isEqualTo(route.returns() == MigrationRoute.Side.LEGACY ? "100" : "100.00");
        }
        assertThat(errors()).isEmpty();
        assertThat(logs.list).filteredOn(e -> e.getLevel() == Level.INFO)
                .extracting(ILoggingEvent::getFormattedMessage).allMatch(m -> m.contains("rule=ID1"));
    }

    @Test
    void aValueDifferenceIsAnErrorWithTheContractFields() {
        legacy.loan = () -> loan("100", "Active");
        modern.loan = () -> loan("100", "Closed");
        assertThat(service(true).getLoanById("L1").getStatus()).isEqualTo("Active");
        assertThat(errors()).singleElement().asString()
                .contains("MIGRATION_DISCREPANCY op=getLoanById key=L1 route=BOTH_RETURN_LEGACY")
                .contains("path=$.status").contains("legacy=\"Active\"").contains("modern=\"Closed\"")
                .contains("category=VALUE_CHANGED");
        assertThat(metrics.mismatches()).isEqualTo(1);
    }

    @Test
    void anErrorOnTheOtherSideNeverReachesTheCaller() {
        legacy.loan = () -> loan("100", "Active");
        modern.loan = () -> { throw new IllegalStateException("modern down"); };
        assertThat(service(true).getLoanById("L1").getStatus()).isEqualTo("Active");
        assertThat(errors()).singleElement().asString().contains("category=OUTCOME_CHANGED").contains("modern down");

        routes.set(MigrationRoute.BOTH_RETURN_MODERN);
        legacy.loan = () -> { throw new RuntimeException("Loan not found: L1"); };
        modern.loan = () -> { throw new RuntimeException("Loan not found: L1"); };
        assertThatThrownBy(() -> service(true).getLoanById("L1")).hasMessage("Loan not found: L1");
        assertThat(errors()).hasSize(1);
        assertThat(metrics.errors()).isEqualTo(3);
    }

    @Test
    void personalDataIsMaskedAndLinesAreCapped() {
        BorrowerDto a = new BorrowerDto();
        a.setEmail("james@example.com");
        a.setPhone("(312) 555-0147");
        BorrowerDto b = new BorrowerDto();
        b.setEmail("other@example.com");
        b.setPhone("(312) 555-0148");
        legacy.borrowers = () -> List.of(a);
        modern.borrowers = () -> List.of(b);
        service(true).getAllBorrowers();
        assertThat(errors()).hasSize(2).noneMatch(m -> m.contains("example.com") || m.contains("555-01"));

        List<PaymentDto> many = new ArrayList<>();
        List<PaymentDto> other = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            many.add(payment("P" + i, "01/0" + (1 + i % 9) + "/2024"));
            other.add(payment("Q" + i, "01/0" + (1 + i % 9) + "/2024"));
        }
        logs.list.clear();
        legacy.payments = () -> many;
        modern.payments = () -> other;
        service(true).getPaymentsByLoan("L1");
        assertThat(errors()).hasSize(MigrationLoanService.MAX_LINES + 1);
        assertThat(errors().get(MigrationLoanService.MAX_LINES)).contains("total=25 (5 not shown)");
    }

    @Test
    void id2OnlyWhenModernIsSortedNewestFirst() {
        PaymentDto older = payment("P1", "12/15/2023");
        PaymentDto newer = payment("P2", "01/15/2024");
        legacy.payments = () -> List.of(older, newer);
        modern.payments = () -> List.of(newer, older);
        service(true).getPaymentsByLoan("L1");
        assertThat(errors()).isEmpty();
        legacy.payments = () -> List.of(newer, older);
        modern.payments = () -> List.of(older, newer);
        service(true).getPaymentsByLoan("L1");
        assertThat(errors()).singleElement().asString().contains("category=ORDER_CHANGED");
    }

    @Test
    void checkOffMeansTimingsOnly() {
        legacy.loan = () -> loan("100", "Active");
        modern.loan = () -> loan("100", "Closed");
        service(false).getLoanById("L1");
        assertThat(logs.list).isEmpty();
        assertThat(metrics.snapshot().get("BOTH_RETURN_LEGACY").get("getLoanById")).containsOnlyKeys("legacy", "modern");
    }

    @Test
    void aRouteChangeDuringACallDoesNotMixRoutes() {
        legacy.loan = () -> {
            routes.set(MigrationRoute.MODERN_ONLY);
            return loan("100", "Active");
        };
        modern.loan = () -> loan("100.00", "Active");
        routes.set(MigrationRoute.BOTH_RETURN_LEGACY);
        assertThat(service(true).getLoanById("L1").getOriginalAmount().toPlainString()).isEqualTo("100");
        assertThat(modern.calls.get()).isEqualTo(1);
        assertThat(metrics.snapshot()).containsOnlyKeys("BOTH_RETURN_LEGACY");
        assertThat(service(true).getLoanById("L1").getOriginalAmount().toPlainString()).isEqualTo("100.00");
    }

    @Test
    void liveRulesAreTheGoldenRules() throws Exception {
        assertThat(Files.readString(Path.of("src/main/resources/migration/allowed-differences.json")))
                .isEqualTo(Files.readString(Path.of("src/test/resources/golden/allowed-differences.json")));
        assertThat(new ParallelRunComparator(new ObjectMapper()).rules()).extracting(ParallelRunComparator.Rule::id)
                .containsExactly("ID1", "ID2");
    }

    static LoanSummaryDto loan(String amount, String status) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber("L1");
        dto.setOriginalAmount(new BigDecimal(amount));
        dto.setStatus(status);
        return dto;
    }

    static PaymentDto payment(String id, String date) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(id);
        dto.setPaymentDate(date);
        return dto;
    }

    static class Fake implements LoanOperations {
        final AtomicInteger calls = new AtomicInteger();
        Supplier<LoanSummaryDto> loan;
        Supplier<List<BorrowerDto>> borrowers;
        Supplier<List<PaymentDto>> payments;

        public List<LoanSummaryDto> getAllLoans() { calls.incrementAndGet(); return List.of(loan.get()); }
        public LoanSummaryDto getLoanById(String id) { calls.incrementAndGet(); return loan.get(); }
        public List<BorrowerDto> getAllBorrowers() { calls.incrementAndGet(); return borrowers.get(); }
        public BorrowerDto getBorrowerById(String id) { calls.incrementAndGet(); return borrowers.get().get(0); }
        public List<PaymentDto> getPaymentsByLoan(String id) { calls.incrementAndGet(); return payments.get(); }
    }
}
