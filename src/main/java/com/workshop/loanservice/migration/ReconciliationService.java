package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.AppProperties;
import com.workshop.loanservice.config.ModernDataSourceConfig;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanProduct;
import com.workshop.loanservice.entity.modern.MigrationErrorSeverity;
import com.workshop.loanservice.entity.modern.MigrationReportEntry;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.entity.modern.StatusEventType;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.LoanAccountStatusHistoryRepository;
import com.workshop.loanservice.repository.modern.LoanProductRepository;
import com.workshop.loanservice.repository.modern.MigrationErrorRepository;
import com.workshop.loanservice.repository.modern.MigrationReportRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import com.workshop.loanservice.repository.modern.PaymentStatusHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.workshop.loanservice.migration.LegacyValueParser.isBlank;
import static com.workshop.loanservice.migration.MigrationService.SRC_ACCOUNTS;
import static com.workshop.loanservice.migration.MigrationService.SRC_BORROWERS;
import static com.workshop.loanservice.migration.MigrationService.SRC_PAYMENTS;
import static com.workshop.loanservice.migration.MigrationService.SRC_PRODUCTS;
import static com.workshop.loanservice.migration.MigrationService.keyOf;
import static com.workshop.loanservice.migration.MigrationService.truncate;

/**
 * Verifies a migration run: row counts (legacy = modern + quarantined), amount sums, FK integrity,
 * MIGRATED audit coverage and field-level spot-checks. Results go to migration_report and the log.
 */
@Service
public class ReconciliationService {

    public static final String ROW_COUNT = "ROW_COUNT";
    public static final String AMOUNT_SUM = "AMOUNT_SUM";
    public static final String FK_ORPHANS = "FK_ORPHANS";
    public static final String AUDIT_COVERAGE = "AUDIT_COVERAGE";
    public static final String SPOT_CHECK = "SPOT_CHECK";
    public static final String OVERALL = "OVERALL";

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final int MAX_MISMATCHES_REPORTED = 10;

    /** Orphan queries against the modern schema; each must return 0. */
    static final Map<String, String> ORPHAN_QUERIES = Map.of(
            "loan_accounts.borrower_id",
            "SELECT COUNT(*) FROM loan_accounts la LEFT JOIN borrowers b ON b.id = la.borrower_id WHERE b.id IS NULL",
            "loan_accounts.product_id",
            "SELECT COUNT(*) FROM loan_accounts la LEFT JOIN loan_products p ON p.id = la.product_id WHERE p.id IS NULL",
            "payments.loan_account_id",
            "SELECT COUNT(*) FROM payments p LEFT JOIN loan_accounts la ON la.id = p.loan_account_id WHERE la.id IS NULL",
            "loan_account_status_history.loan_account_id",
            "SELECT COUNT(*) FROM loan_account_status_history h LEFT JOIN loan_accounts la ON la.id = h.loan_account_id "
                    + "WHERE la.id IS NULL",
            "payment_status_history.payment_id",
            "SELECT COUNT(*) FROM payment_status_history h LEFT JOIN payments p ON p.id = h.payment_id WHERE p.id IS NULL");

    private final LegacyBorrowerRepository legacyBorrowers;
    private final LegacyLoanProductRepository legacyProducts;
    private final LegacyLoanAccountRepository legacyAccounts;
    private final LegacyPaymentRepository legacyPayments;
    private final BorrowerRepository borrowers;
    private final LoanProductRepository products;
    private final LoanAccountRepository accounts;
    private final PaymentRepository payments;
    private final LoanAccountStatusHistoryRepository accountHistory;
    private final PaymentStatusHistoryRepository paymentHistory;
    private final MigrationErrorRepository migrationErrors;
    private final MigrationReportRepository migrationReport;
    private final JdbcTemplate modernJdbc;
    private final TransactionTemplate modernTx;
    private final AppProperties properties;
    private final Clock clock;

    public ReconciliationService(LegacyBorrowerRepository legacyBorrowers,
                                 LegacyLoanProductRepository legacyProducts,
                                 LegacyLoanAccountRepository legacyAccounts,
                                 LegacyPaymentRepository legacyPayments,
                                 BorrowerRepository borrowers,
                                 LoanProductRepository products,
                                 LoanAccountRepository accounts,
                                 PaymentRepository payments,
                                 LoanAccountStatusHistoryRepository accountHistory,
                                 PaymentStatusHistoryRepository paymentHistory,
                                 MigrationErrorRepository migrationErrors,
                                 MigrationReportRepository migrationReport,
                                 @Qualifier("modernJdbcTemplate") JdbcTemplate modernJdbc,
                                 @Qualifier(ModernDataSourceConfig.TRANSACTION_MANAGER) PlatformTransactionManager modernTm,
                                 AppProperties properties,
                                 Clock clock) {
        this.legacyBorrowers = legacyBorrowers;
        this.legacyProducts = legacyProducts;
        this.legacyAccounts = legacyAccounts;
        this.legacyPayments = legacyPayments;
        this.borrowers = borrowers;
        this.products = products;
        this.accounts = accounts;
        this.payments = payments;
        this.accountHistory = accountHistory;
        this.paymentHistory = paymentHistory;
        this.migrationErrors = migrationErrors;
        this.migrationReport = migrationReport;
        this.modernJdbc = modernJdbc;
        this.modernTx = new TransactionTemplate(modernTm);
        this.properties = properties;
        this.clock = clock;
    }

    public ReconciliationReport reconcile(String runId) {
        return modernTx.execute(status -> doReconcile(runId));
    }

    private ReconciliationReport doReconcile(String runId) {
        Map<String, Set<String>> quarantined = new HashMap<>();
        migrationErrors.findByRunIdOrderByIdAsc(runId).stream()
                .filter(e -> e.getSeverity() == MigrationErrorSeverity.ERROR)
                .filter(e -> !MigrationService.DUPLICATE_KEY_MESSAGE.equals(e.getErrorMessage()))
                .forEach(e -> quarantined.computeIfAbsent(e.getSourceTable(), t -> new HashSet<>()).add(e.getSourceKey()));

        List<LegacyBorrower> legacyB = included(legacyBorrowers.findAll(), LegacyBorrower::getBorrowerId,
                quarantined.get(SRC_BORROWERS));
        List<LegacyLoanProduct> legacyP = included(legacyProducts.findAll(), LegacyLoanProduct::getProductCode,
                quarantined.get(SRC_PRODUCTS));
        List<LegacyLoanAccount> legacyA = included(legacyAccounts.findAll(), LegacyLoanAccount::getLoanAccountNumber,
                quarantined.get(SRC_ACCOUNTS));
        List<LegacyPayment> legacyPm = included(legacyPayments.findAll(), LegacyPayment::getPaymentSequenceNumber,
                quarantined.get(SRC_PAYMENTS));

        List<ReconciliationCheck> checks = new ArrayList<>();
        checks.add(rowCount("borrowers", legacyBorrowers.count(), legacyB.size()));
        checks.add(rowCount("loan_products", legacyProducts.count(), legacyP.size()));
        checks.add(rowCount("loan_accounts", legacyAccounts.count(), legacyA.size()));
        checks.add(rowCount("payments", legacyPayments.count(), legacyPm.size()));

        checks.add(amountSum("borrowers.annual_income", legacyB, LegacyBorrower::getAnnualIncome));
        checks.add(amountSum("loan_products.min_amount", legacyP, LegacyLoanProduct::getMinAmount));
        checks.add(amountSum("loan_products.max_amount", legacyP, LegacyLoanProduct::getMaxAmount));
        checks.add(amountSum("loan_accounts.original_amount", legacyA, LegacyLoanAccount::getOriginalAmount));
        checks.add(amountSum("loan_accounts.current_balance", legacyA, LegacyLoanAccount::getCurrentBalance));
        checks.add(amountSum("loan_accounts.monthly_payment", legacyA, LegacyLoanAccount::getMonthlyPayment));
        checks.add(amountSum("loan_accounts.escrow_balance", legacyA, LegacyLoanAccount::getEscrowBalance));
        checks.add(amountSum("loan_accounts.appraised_value", legacyA, LegacyLoanAccount::getAppraisedValue));
        checks.add(amountSum("payments.total_amount", legacyPm, LegacyPayment::getTotalAmount));
        checks.add(amountSum("payments.principal_amount", legacyPm, LegacyPayment::getPrincipalAmount));
        checks.add(amountSum("payments.interest_amount", legacyPm, LegacyPayment::getInterestAmount));
        checks.add(amountSum("payments.escrow_amount", legacyPm, LegacyPayment::getEscrowAmount));
        checks.add(amountSum("payments.late_fee", legacyPm, LegacyPayment::getLateFee));

        ORPHAN_QUERIES.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            long orphans = count(e.getValue());
            checks.add(new ReconciliationCheck(FK_ORPHANS, e.getKey(), "0", String.valueOf(orphans), orphans == 0,
                    e.getValue()));
        });

        long accountsWithoutAudit = accountHistory.countLoanAccountsWithoutEvent(StatusEventType.MIGRATED);
        checks.add(new ReconciliationCheck(AUDIT_COVERAGE, "loan_account_status_history", "0",
                String.valueOf(accountsWithoutAudit), accountsWithoutAudit == 0, "loan accounts without a MIGRATED event"));
        long paymentsWithoutAudit = paymentHistory.countPaymentsWithoutEvent(StatusEventType.MIGRATED);
        checks.add(new ReconciliationCheck(AUDIT_COVERAGE, "payment_status_history", "0",
                String.valueOf(paymentsWithoutAudit), paymentsWithoutAudit == 0, "payments without a MIGRATED event"));

        checks.add(spotCheck("borrowers", legacyB, LegacyBorrower::getBorrowerId,
                index(borrowers.findAll(), Borrower::getExternalId), ReconciliationService::compareBorrower));
        checks.add(spotCheck("loan_products", legacyP, LegacyLoanProduct::getProductCode,
                index(products.findAll(), LoanProduct::getCode), ReconciliationService::compareProduct));
        checks.add(spotCheck("loan_accounts", legacyA, LegacyLoanAccount::getLoanAccountNumber,
                index(accounts.findAllWithBorrowerAndProduct(), LoanAccount::getAccountNumber),
                ReconciliationService::compareAccount));
        checks.add(spotCheck("payments", legacyPm, LegacyPayment::getPaymentSequenceNumber,
                index(payments.findAllWithLoanAccount(), Payment::getExternalRef),
                ReconciliationService::comparePayment));

        long quarantinedRows = legacyBorrowers.count() + legacyProducts.count() + legacyAccounts.count()
                + legacyPayments.count() - legacyB.size() - legacyP.size() - legacyA.size() - legacyPm.size();
        boolean passed = checks.stream().allMatch(ReconciliationCheck::passed);
        int sample = properties.getMigration().getSpotCheckSampleSize();
        boolean sampled = sample > 0 && Stream.of(legacyB, legacyP, legacyA, legacyPm).anyMatch(l -> l.size() > sample);
        boolean fullMatch = passed && quarantinedRows == 0 && !sampled;
        checks.add(new ReconciliationCheck(OVERALL, "all", null, null, passed,
                "fullMatch=" + fullMatch + ", quarantinedRows=" + quarantinedRows
                        + ", spotCheck=" + (sampled ? "sampled(" + sample + " per table)" : "all rows")));

        LocalDateTime now = LocalDateTime.now(clock);
        for (ReconciliationCheck check : checks) {
            MigrationReportEntry entry = new MigrationReportEntry();
            entry.setRunId(runId);
            entry.setCheckName(check.checkName());
            entry.setEntityName(check.entityName());
            entry.setLegacyValue(truncate(check.legacyValue(), 100));
            entry.setModernValue(truncate(check.modernValue(), 100));
            entry.setPassed(check.passed());
            entry.setDetails(truncate(check.details(), 1000));
            entry.setCreatedAt(now);
            migrationReport.save(entry);
            String line = String.format("RECON %s [%s] %s %s legacy=%s modern=%s %s", runId,
                    check.passed() ? "PASS" : "FAIL", check.checkName(), check.entityName(), check.legacyValue(),
                    check.modernValue(), Objects.toString(check.details(), ""));
            if (check.passed()) {
                log.info(line);
            } else {
                log.warn(line);
            }
        }
        return new ReconciliationReport(runId, passed, fullMatch, (int) quarantinedRows, List.copyOf(checks));
    }

    private ReconciliationCheck rowCount(String table, long legacyRows, long expectedModernRows) {
        long modernRows = count("SELECT COUNT(*) FROM " + table);
        return new ReconciliationCheck(ROW_COUNT, table, String.valueOf(legacyRows), String.valueOf(modernRows),
                modernRows == expectedModernRows, "quarantined=" + (legacyRows - expectedModernRows)
                        + ", expectedModern=" + expectedModernRows);
    }

    /** Legacy sum over migrated rows (null/blank = 0) vs SQL SUM on the modern column. */
    private <L> ReconciliationCheck amountSum(String column, List<L> legacyRows, Function<L, String> raw) {
        BigDecimal legacySum = legacyRows.stream()
                .map(row -> raw.apply(row))
                .filter(v -> !isBlank(v))
                .map(v -> new BigDecimal(v.trim().replace(",", "")))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String[] parts = column.split("\\.");
        BigDecimal modernSum = modernJdbc.queryForObject(
                "SELECT COALESCE(SUM(" + parts[1] + "), 0) FROM " + parts[0], BigDecimal.class);
        boolean passed = modernSum != null && legacySum.compareTo(modernSum) == 0;
        return new ReconciliationCheck(AMOUNT_SUM, column, legacySum.toPlainString(),
                modernSum == null ? null : modernSum.toPlainString(), passed, null);
    }

    private <L, M> ReconciliationCheck spotCheck(String table, List<L> legacyRows, Function<L, String> rawKey,
                                                 Map<String, M> modernByKey, BiConsumer<FieldComparison, Pair<L, M>> compare) {
        int sample = properties.getMigration().getSpotCheckSampleSize();
        List<L> rows = legacyRows.stream()
                .sorted(Comparator.comparing(row -> keyOf(rawKey.apply(row))))
                .limit(sample > 0 ? sample : Long.MAX_VALUE)
                .toList();
        List<String> mismatches = new ArrayList<>();
        int matched = 0;
        for (L row : rows) {
            String key = keyOf(rawKey.apply(row));
            M modern = modernByKey.get(key);
            FieldComparison comparison = new FieldComparison(key);
            if (modern == null) {
                comparison.missing();
            } else {
                compare.accept(comparison, new Pair<>(row, modern));
            }
            if (comparison.mismatches().isEmpty()) {
                matched++;
            } else {
                mismatches.addAll(comparison.mismatches());
            }
        }
        String details = mismatches.isEmpty() ? "all fields match"
                : mismatches.stream().limit(MAX_MISMATCHES_REPORTED).collect(Collectors.joining("; "));
        return new ReconciliationCheck(SPOT_CHECK, table, String.valueOf(rows.size()), String.valueOf(matched),
                mismatches.isEmpty(), details);
    }

    record Pair<L, M>(L legacy, M modern) {
    }

    static void compareBorrower(FieldComparison c, Pair<LegacyBorrower, Borrower> p) {
        LegacyBorrower l = p.legacy();
        Borrower m = p.modern();
        c.text("BORR_FST_NM", l.getFirstName(), m.getFirstName());
        c.text("BORR_LST_NM", l.getLastName(), m.getLastName());
        c.text("BORR_MID_INIT", l.getMiddleInitial(), m.getMiddleInitial());
        c.check("BORR_SSN_ENCR", isBlank(l.getSsnEncrypted()) ? m.getSsnHash() == null
                : m.getSsnHash() != null && m.getSsnHash().startsWith(SsnHasher.PREFIX)
                        && !m.getSsnHash().contains(l.getSsnEncrypted().trim()));
        c.date("BORR_DOB_DT", l.getDateOfBirth(), m.getDateOfBirth());
        c.text("BORR_ADDR_LN1", l.getAddressLine1(), m.getAddressLine1());
        c.text("BORR_ADDR_LN2", l.getAddressLine2(), m.getAddressLine2());
        c.text("BORR_CTY_NM", l.getCity(), m.getCity());
        c.text("BORR_ST_CD", l.getStateCode(), m.getState());
        c.text("BORR_ZIP_CD", l.getZipCode(), m.getZipCode());
        c.text("BORR_PH_NBR", l.getPhoneNumber(), m.getPhone());
        c.text("BORR_EMAIL_ADDR", l.getEmail(), m.getEmail());
        c.integer("BORR_CRDT_SCR", l.getCreditScore(), m.getCreditScore());
        c.text("BORR_EMP_STAT", l.getEmploymentStatus(), m.getEmploymentStatus());
        c.amount("BORR_ANN_INCM", l.getAnnualIncome(), m.getAnnualIncome());
        c.text("BORR_STAT_CD", l.getStatusCode(), LegacyValueParser.legacyCodeOf(m.getStatus()));
        c.timestamp("BORR_CRET_DT", l.getCreatedDate(), m.getCreatedAt());
        c.timestamp("BORR_UPDT_DT", l.getUpdatedDate(), m.getUpdatedAt());
    }

    static void compareProduct(FieldComparison c, Pair<LegacyLoanProduct, LoanProduct> p) {
        LegacyLoanProduct l = p.legacy();
        LoanProduct m = p.modern();
        c.text("PROD_DESC_TXT", l.getDescription(), m.getName());
        c.text("PROD_TYP_CD", l.getTypeCode(), m.getType());
        c.integer("PROD_TERM_MOS", l.getTermMonths(), m.getTermMonths());
        c.text("PROD_RT_TYP", l.getRateType(), m.getRateType());
        c.amount("PROD_MIN_AMT", l.getMinAmount(), m.getMinAmount());
        c.amount("PROD_MAX_AMT", l.getMaxAmount(), m.getMaxAmount());
        c.text("PROD_STAT_CD", l.getStatusCode(), LegacyValueParser.legacyProductStatusOf(m.getActive()));
        c.date("PROD_EFF_DT", l.getEffectiveDate(), m.getEffectiveDate());
        c.date("PROD_EXP_DT", l.getExpirationDate(), m.getExpirationDate());
    }

    static void compareAccount(FieldComparison c, Pair<LegacyLoanAccount, LoanAccount> p) {
        LegacyLoanAccount l = p.legacy();
        LoanAccount m = p.modern();
        c.text("BORR_ID", l.getBorrowerId(), m.getBorrower().getExternalId());
        c.text("PROD_CD", l.getProductCode(), m.getProduct().getCode());
        c.amount("LN_ORIG_AMT", l.getOriginalAmount(), m.getOriginalAmount());
        c.amount("LN_CURR_BAL", l.getCurrentBalance(), m.getCurrentBalance());
        c.amount("LN_INT_RT", l.getInterestRate(), m.getInterestRate());
        c.integer("LN_TERM_MOS", l.getTermMonths(), m.getTermMonths());
        c.amount("LN_PMT_AMT", l.getMonthlyPayment(), m.getMonthlyPayment());
        c.date("LN_ORIG_DT", l.getOriginationDate(), m.getOriginationDate());
        c.date("LN_MAT_DT", l.getMaturityDate(), m.getMaturityDate());
        c.date("LN_1ST_PMT_DT", l.getFirstPaymentDate(), m.getFirstPaymentDate());
        c.date("LN_NXT_PMT_DT", l.getNextPaymentDate(), m.getNextPaymentDate());
        c.text("LN_STAT_CD", l.getStatusCode(), LegacyValueParser.legacyCodeOf(m.getStatus()));
        c.integer("LN_DLQ_DAYS", l.getDelinquencyDays(), m.getDelinquencyDays());
        c.amount("LN_ESCROW_BAL", l.getEscrowBalance(), m.getEscrowBalance());
        c.amount("LN_LTV_PCT", l.getLtvPercent(), m.getLtvPercent());
        c.text("PROP_ADDR_LN1", l.getPropertyAddress(), m.getPropertyAddress());
        c.text("PROP_CTY_NM", l.getPropertyCity(), m.getPropertyCity());
        c.text("PROP_ST_CD", l.getPropertyState(), m.getPropertyState());
        c.text("PROP_ZIP_CD", l.getPropertyZip(), m.getPropertyZip());
        c.text("PROP_TYP_CD", l.getPropertyType(), LegacyValueParser.legacyCodeOf(m.getPropertyType()));
        c.amount("PROP_APRS_VAL", l.getAppraisedValue(), m.getAppraisedValue());
        c.timestamp("LN_CRET_DT", l.getCreatedDate(), m.getCreatedAt());
        c.timestamp("LN_UPDT_DT", l.getUpdatedDate(), m.getUpdatedAt());
    }

    static void comparePayment(FieldComparison c, Pair<LegacyPayment, Payment> p) {
        LegacyPayment l = p.legacy();
        Payment m = p.modern();
        c.text("LN_ACCT_NBR", l.getLoanAccountNumber(), m.getLoanAccount().getAccountNumber());
        c.date("PMT_DT", l.getPaymentDate(), m.getPaymentDate());
        c.amount("PMT_AMT", l.getTotalAmount(), m.getTotalAmount());
        c.amount("PMT_PRIN_AMT", l.getPrincipalAmount(), m.getPrincipalAmount());
        c.amount("PMT_INT_AMT", l.getInterestAmount(), m.getInterestAmount());
        c.amount("PMT_ESCROW_AMT", l.getEscrowAmount(), m.getEscrowAmount());
        c.amount("PMT_LATE_FEE", l.getLateFee(), m.getLateFee());
        c.text("PMT_TYP_CD", l.getTypeCode(), LegacyValueParser.legacyCodeOf(m.getType()));
        c.text("PMT_STAT_CD", l.getStatusCode(), LegacyValueParser.legacyCodeOf(m.getStatus()));
        c.date("PMT_RECV_DT", l.getReceivedDate(), m.getReceivedDate());
        c.date("PMT_PROC_DT", l.getProcessedDate(), m.getProcessedDate());
        c.timestamp("PMT_CRET_DT", l.getCreatedDate(), m.getCreatedAt());
        c.timestamp("PMT_UPDT_DT", l.getUpdatedDate(), m.getUpdatedAt());
    }

    private long count(String sql) {
        Long value = modernJdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    /**
     * Legacy rows that should exist in the modern schema, mirroring the migration's row selection: blank keys,
     * later duplicates of a trimmed key, and keys quarantined for malformed values are excluded.
     */
    private static <L> List<L> included(List<L> rows, Function<L, String> rawKey, Set<String> quarantinedKeys) {
        Set<String> quarantinedSet = quarantinedKeys == null ? Set.of() : quarantinedKeys;
        Set<String> seen = new HashSet<>();
        List<L> included = new ArrayList<>();
        for (L row : rows) {
            String key = keyOf(rawKey.apply(row));
            if (!key.isEmpty() && seen.add(key) && !quarantinedSet.contains(key)) {
                included.add(row);
            }
        }
        return included;
    }

    private static <M> Map<String, M> index(List<M> rows, Function<M, String> key) {
        Map<String, M> byKey = new HashMap<>();
        rows.forEach(row -> byKey.put(key.apply(row), row));
        return byKey;
    }

    /** Compares modern typed values back against the raw legacy strings, independent of the transformer. */
    static final class FieldComparison {
        private final String key;
        private final List<String> mismatches = new ArrayList<>();

        FieldComparison(String key) {
            this.key = key;
        }

        List<String> mismatches() {
            return mismatches;
        }

        void missing() {
            mismatches.add(key + ": missing in modern schema");
        }

        void check(String field, boolean ok) {
            if (!ok) {
                mismatches.add(key + "." + field);
            }
        }

        void text(String field, String legacy, String modern) {
            String l = isBlank(legacy) ? null : legacy.trim();
            String m = isBlank(modern) ? null : modern.trim();
            if (!Objects.equals(l, m)) {
                mismatches.add(key + "." + field + " legacy='" + legacy + "' modern='" + modern + "'");
            }
        }

        void amount(String field, String legacy, BigDecimal modern) {
            BigDecimal l = isBlank(legacy) ? null : new BigDecimal(legacy.trim().replace(",", ""));
            boolean equal = l == null ? modern == null : modern != null && l.compareTo(modern) == 0;
            if (!equal) {
                mismatches.add(key + "." + field + " legacy='" + legacy + "' modern=" + modern);
            }
        }

        void integer(String field, String legacy, Integer modern) {
            text(field, isBlank(legacy) ? null : String.valueOf(Integer.parseInt(legacy.trim())),
                    modern == null ? null : String.valueOf(modern));
        }

        void date(String field, String legacy, LocalDate modern) {
            text(field, legacy, modern == null ? null : modern.format(LegacyValueParser.LEGACY_DATE));
        }

        void timestamp(String field, String legacy, LocalDateTime modern) {
            if (isBlank(legacy)) {
                return;
            }
            date(field, legacy, modern == null ? null : modern.toLocalDate());
        }
    }
}
