package com.workshop.loanservice.migration.parallelrun;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.service.LoanOperations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * {@code mode=migration}: runs legacy and/or modern as the current {@link MigrationRoute} says, returns the chosen
 * side's result (or exception) unchanged, and compares both sides at DTO level (section 4.8, R3).
 */
public class MigrationLoanService implements LoanOperations {

    public static final String DISCREPANCY_LOGGER = "MIGRATION_DISCREPANCY";
    static final int MAX_LINES = 20;
    private static final Logger DISCREPANCY = LoggerFactory.getLogger(DISCREPANCY_LOGGER);
    private static final Pattern EMAIL = Pattern.compile("[^\"\\s@]+@[^\"\\s@]+");
    private static final Pattern PHONE = Pattern.compile("\\(?\\d{3}\\)?[ -.]?\\d{3}[-.]\\d{4}");

    private final LoanOperations legacy;
    private final LoanOperations modern;
    private final MigrationRouteHolder routes;
    private final ParallelRunComparator comparator;
    private final ParallelRunMetrics metrics;
    private final boolean discrepancyCheck;

    public MigrationLoanService(LoanOperations legacy, LoanOperations modern, MigrationRouteHolder routes,
                                ParallelRunComparator comparator, ParallelRunMetrics metrics, boolean discrepancyCheck) {
        this.legacy = legacy;
        this.modern = modern;
        this.routes = routes;
        this.comparator = comparator;
        this.metrics = metrics;
        this.discrepancyCheck = discrepancyCheck;
    }

    @Override
    public List<LoanSummaryDto> getAllLoans() {
        return call("getAllLoans", "-", "loans-list", legacy::getAllLoans, modern::getAllLoans);
    }

    @Override
    public LoanSummaryDto getLoanById(String id) {
        return call("getLoanById", id, "loan-" + id, () -> legacy.getLoanById(id), () -> modern.getLoanById(id));
    }

    @Override
    public List<BorrowerDto> getAllBorrowers() {
        return call("getAllBorrowers", "-", "borrowers-list", legacy::getAllBorrowers, modern::getAllBorrowers);
    }

    @Override
    public BorrowerDto getBorrowerById(String id) {
        return call("getBorrowerById", id, "borrower-" + id, () -> legacy.getBorrowerById(id), () -> modern.getBorrowerById(id));
    }

    @Override
    public List<PaymentDto> getPaymentsByLoan(String id) {
        return call("getPaymentsByLoan", id, "payments-" + id, () -> legacy.getPaymentsByLoan(id),
                () -> modern.getPaymentsByLoan(id));
    }

    private record Outcome<T>(T value, RuntimeException error) {
    }

    private <T> T call(String op, String key, String caseName, Supplier<T> legacyCall, Supplier<T> modernCall) {
        MigrationRoute route = routes.get();
        boolean legacyFirst = route.returns() == MigrationRoute.Side.LEGACY;
        Outcome<T> legacyOutcome = null;
        Outcome<T> modernOutcome = null;
        if (legacyFirst) {
            legacyOutcome = run(route, op, MigrationRoute.Side.LEGACY, legacyCall);
            if (route.callModern()) {
                modernOutcome = run(route, op, MigrationRoute.Side.MODERN, modernCall);
            }
        } else {
            modernOutcome = run(route, op, MigrationRoute.Side.MODERN, modernCall);
            if (route.callLegacy()) {
                legacyOutcome = run(route, op, MigrationRoute.Side.LEGACY, legacyCall);
            }
        }
        if (route.compares() && discrepancyCheck) {
            compare(route, op, key, caseName, legacyOutcome, modernOutcome);
        }
        Outcome<T> returned = legacyFirst ? legacyOutcome : modernOutcome;
        if (returned.error() != null) {
            throw returned.error();
        }
        return returned.value();
    }

    private <T> Outcome<T> run(MigrationRoute route, String op, MigrationRoute.Side side, Supplier<T> call) {
        long start = System.nanoTime();
        try {
            T value = call.get();
            metrics.time(route, op, side, System.nanoTime() - start, false);
            return new Outcome<>(value, null);
        } catch (RuntimeException e) {
            metrics.time(route, op, side, System.nanoTime() - start, true);
            return new Outcome<>(null, e);
        }
    }

    private void compare(MigrationRoute route, String op, String key, String caseName, Outcome<?> l, Outcome<?> m) {
        String prefix = "MIGRATION_DISCREPANCY op=" + op + " key=" + key + " route=" + route;
        if (l.error() != null || m.error() != null) {
            boolean same = l.error() != null && m.error() != null
                    && l.error().getClass().equals(m.error().getClass())
                    && Objects.equals(l.error().getMessage(), m.error().getMessage());
            metrics.compared(route, op, same, 0);
            if (!same) {
                RuntimeException failed = l.error() != null ? l.error() : m.error();
                DISCREPANCY.error("{} category=OUTCOME_CHANGED legacy={} modern={}", prefix, describe(l), describe(m), failed);
            }
            return;
        }
        ParallelRunComparator.Result result = comparator.compare(caseName, l.value(), m.value());
        metrics.compared(route, op, result.matches(), result.approved().size());
        for (int i = 0; i < result.approved().size(); i++) {
            ParallelRunComparator.Difference d = result.approved().get(i);
            DISCREPANCY.info("APPROVED_DIFFERENCE op={} key={} route={} rule={} path={} legacy={} modern={}", op, key,
                    route, result.approvedBy().get(i), d.path(), mask(d.legacy()), mask(d.modern()));
        }
        List<ParallelRunComparator.Difference> found = result.discrepancies();
        for (int i = 0; i < Math.min(MAX_LINES, found.size()); i++) {
            ParallelRunComparator.Difference d = found.get(i);
            DISCREPANCY.error("{} path={} legacy={} modern={} category={}", prefix, d.path(), mask(d.legacy()),
                    mask(d.modern()), d.category());
        }
        if (found.size() > MAX_LINES) {
            DISCREPANCY.error("{} total={} ({} not shown)", prefix, found.size(), found.size() - MAX_LINES);
        }
    }

    private static String describe(Outcome<?> outcome) {
        return outcome.error() == null ? "returned"
                : "threw " + outcome.error().getClass().getName() + ": " + mask(outcome.error().getMessage());
    }

    static String mask(String value) {
        if (value == null) {
            return null;
        }
        return PHONE.matcher(EMAIL.matcher(value).replaceAll("****")).replaceAll("****");
    }
}
