package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.ModernDataSourceConfig;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanProduct;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * One-way, read-only-on-legacy migration of the CDW_* tables into the modern schema, followed by
 * reconciliation. Malformed rows are quarantined into migration_errors (never silently dropped);
 * rows already present in the modern schema (re-run) are skipped and reported.
 */
@Service
public class MigrationService {

    public static final String SRC_BORROWERS = "CDW_BORR_MSTR";
    public static final String SRC_PRODUCTS = "CDW_LN_PROD";
    public static final String SRC_ACCOUNTS = "CDW_LN_ACCT";
    public static final String SRC_PAYMENTS = "CDW_PMT_HIST";

    private static final Logger log = LoggerFactory.getLogger(MigrationService.class);
    private static final int RAW_VALUE_MAX = 255;
    private static final int MESSAGE_MAX = 500;
    private static final int KEY_MAX = 50;
    static final String DUPLICATE_KEY_MESSAGE = "duplicate key after trimming; row quarantined";

    private final LegacyBorrowerRepository legacyBorrowers;
    private final LegacyLoanProductRepository legacyProducts;
    private final LegacyLoanAccountRepository legacyAccounts;
    private final LegacyPaymentRepository legacyPayments;
    private final BorrowerRepository borrowers;
    private final LoanProductRepository products;
    private final LoanAccountRepository accounts;
    private final PaymentRepository payments;
    private final MigrationErrorRepository migrationErrors;
    private final LegacyToModernTransformer transformer;
    private final ReconciliationService reconciliationService;
    private final TransactionTemplate modernTx;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();

    public MigrationService(LegacyBorrowerRepository legacyBorrowers,
                            LegacyLoanProductRepository legacyProducts,
                            LegacyLoanAccountRepository legacyAccounts,
                            LegacyPaymentRepository legacyPayments,
                            BorrowerRepository borrowers,
                            LoanProductRepository products,
                            LoanAccountRepository accounts,
                            PaymentRepository payments,
                            MigrationErrorRepository migrationErrors,
                            LegacyToModernTransformer transformer,
                            ReconciliationService reconciliationService,
                            @Qualifier(ModernDataSourceConfig.TRANSACTION_MANAGER) PlatformTransactionManager modernTm,
                            Clock clock) {
        this.legacyBorrowers = legacyBorrowers;
        this.legacyProducts = legacyProducts;
        this.legacyAccounts = legacyAccounts;
        this.legacyPayments = legacyPayments;
        this.borrowers = borrowers;
        this.products = products;
        this.accounts = accounts;
        this.payments = payments;
        this.migrationErrors = migrationErrors;
        this.transformer = transformer;
        this.reconciliationService = reconciliationService;
        this.modernTx = new TransactionTemplate(modernTm);
        this.clock = clock;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Migrates all legacy rows in one modern-side transaction, then reconciles. */
    public MigrationResult migrate() {
        if (!running.compareAndSet(false, true)) {
            throw new MigrationInProgressException();
        }
        try {
            String runId = UUID.randomUUID().toString();
            LocalDateTime startedAt = LocalDateTime.now(clock);
            log.info("Migration run {} started", runId);
            Run run = modernTx.execute(status -> migrateAll(runId, startedAt));
            ReconciliationReport report = reconciliationService.reconcile(runId);
            MigrationResult result = new MigrationResult(runId, startedAt, LocalDateTime.now(clock),
                    run.counts, run.issues, report);
            run.counts.forEach(c -> log.info("Migration run {}: {} -> {}: legacy={} migrated={} alreadyPresent={} "
                            + "quarantined={} warnings={}", runId, c.sourceTable(), c.targetTable(), c.legacyRows(),
                    c.migrated(), c.alreadyPresent(), c.quarantined(), c.warnings()));
            log.info("Migration run {} finished: reconciliation {} (fullMatch={}, quarantinedRows={})", runId,
                    report.passed() ? "PASSED" : "FAILED", report.fullMatch(), report.quarantinedRows());
            return result;
        } finally {
            running.set(false);
        }
    }

    private Run migrateAll(String runId, LocalDateTime startedAt) {
        Run run = new Run(runId, startedAt);

        KeyIndex<Borrower> borrowerByKey = run.migrate(SRC_BORROWERS, "borrowers",
                legacyBorrowers.findAll(), LegacyBorrower::getBorrowerId,
                key -> borrowers.findByExternalId(key),
                src -> transformer.toBorrower(src, startedAt),
                borrowers::save);

        KeyIndex<LoanProduct> productByKey = run.migrate(SRC_PRODUCTS, "loan_products",
                legacyProducts.findAll(), LegacyLoanProduct::getProductCode,
                key -> products.findByCode(key),
                transformer::toLoanProduct,
                products::save);

        KeyIndex<LoanAccount> accountByKey = run.migrate(SRC_ACCOUNTS, "loan_accounts",
                legacyAccounts.findAll(), LegacyLoanAccount::getLoanAccountNumber,
                key -> accounts.findByAccountNumber(key),
                src -> transformer.toLoanAccount(src, key -> borrowerByKey.resolve(src.getBorrowerId()),
                        key -> productByKey.resolve(src.getProductCode()), startedAt),
                account -> {
                    account.recordMigration(startedAt);
                    return accounts.save(account);
                });

        run.migrate(SRC_PAYMENTS, "payments",
                legacyPayments.findAll(), LegacyPayment::getPaymentSequenceNumber,
                key -> payments.findByExternalRef(key),
                src -> transformer.toPayment(src, key -> accountByKey.resolve(src.getLoanAccountNumber()), startedAt),
                payment -> {
                    payment.recordMigration(startedAt);
                    return payments.save(payment);
                });
        return run;
    }

    private final class Run {
        private final String runId;
        private final LocalDateTime at;
        private final List<EntityCounts> counts = new ArrayList<>();
        private final List<MigrationIssue> issues = new ArrayList<>();

        private Run(String runId, LocalDateTime at) {
            this.runId = runId;
            this.at = at;
        }

        /** Returns the modern entities (migrated or already present) by trimmed legacy key, for FK resolution. */
        private <L, M> KeyIndex<M> migrate(String sourceTable, String targetTable, List<L> legacyRows,
                                              Function<L, String> rawKey,
                                              Function<String, Optional<M>> existing,
                                              Function<L, Transformed<M>> transform,
                                              Function<M, M> save) {
            // Legacy scan order is kept so modern surrogate ids follow it and id-ordered reads match legacy order.
            List<L> rows = List.copyOf(legacyRows);
            KeyIndex<M> byKey = new KeyIndex<>();
            Set<String> seen = new HashSet<>();
            int migrated = 0;
            int alreadyPresent = 0;
            int quarantined = 0;
            int warnings = 0;
            for (L row : rows) {
                String key = keyOf(rawKey.apply(row));
                if (!key.isEmpty() && !seen.add(key)) {
                    byKey.duplicateKeys.add(key);
                    record(MigrationErrorSeverity.ERROR, sourceTable, key,
                            new FieldIssue("key", rawKey.apply(row), DUPLICATE_KEY_MESSAGE));
                    quarantined++;
                    continue;
                }
                Optional<M> present = key.isEmpty() ? Optional.empty() : existing.apply(key);
                if (present.isPresent()) {
                    byKey.put(key, rawKey.apply(row), present.get());
                    record(MigrationErrorSeverity.WARNING, sourceTable, key,
                            new FieldIssue("key", key, "already present in " + targetTable + "; skipped"));
                    alreadyPresent++;
                    warnings++;
                    continue;
                }
                Transformed<M> result = transform.apply(row);
                if (!result.ok()) {
                    result.errors().forEach(issue -> record(MigrationErrorSeverity.ERROR, sourceTable, key, issue));
                    log.warn("Quarantined {} row '{}': {}", sourceTable, key, result.errors());
                    quarantined++;
                    continue;
                }
                result.warnings().forEach(issue -> record(MigrationErrorSeverity.WARNING, sourceTable, key, issue));
                warnings += result.warnings().size();
                byKey.put(key, rawKey.apply(row), save.apply(result.entity()));
                migrated++;
            }
            counts.add(new EntityCounts(sourceTable, targetTable, rows.size(), migrated, alreadyPresent,
                    quarantined, warnings));
            return byKey;
        }

        private void record(MigrationErrorSeverity severity, String sourceTable, String key, FieldIssue issue) {
            MigrationError error = new MigrationError();
            error.setRunId(runId);
            error.setSourceTable(sourceTable);
            error.setSourceKey(key.isEmpty() ? "<blank>" : truncate(key, KEY_MAX));
            error.setFieldName(issue.field());
            error.setRawValue(truncate(issue.rawValue(), RAW_VALUE_MAX));
            error.setErrorMessage(truncate(issue.message(), MESSAGE_MAX));
            error.setSeverity(severity);
            error.setCreatedAt(at);
            migrationErrors.save(error);
            issues.add(new MigrationIssue(severity, sourceTable, error.getSourceKey(), issue.field(), issue.message()));
        }
    }

    /**
     * Modern entities by trimmed legacy key. When a key had trimmed duplicates, only an FK whose raw value equals the
     * surviving row's raw key resolves; any other spelling is ambiguous and is left unresolved (quarantined).
     */
    static final class KeyIndex<M> {
        private final Map<String, M> byKey = new HashMap<>();
        private final Map<String, String> rawByKey = new HashMap<>();
        private final Set<String> duplicateKeys = new HashSet<>();

        void put(String key, String raw, M entity) {
            byKey.put(key, entity);
            rawByKey.put(key, raw);
        }

        M resolve(String rawFk) {
            String key = keyOf(rawFk);
            if (duplicateKeys.contains(key) && !Objects.equals(rawFk, rawByKey.get(key))) {
                return null;
            }
            return byKey.get(key);
        }
    }

    static String keyOf(String raw) {
        return raw == null ? "" : raw.trim();
    }

    static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
