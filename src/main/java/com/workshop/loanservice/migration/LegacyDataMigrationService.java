package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.workshop.loanservice.migration.LegacyValueParser.activeFlag;
import static com.workshop.loanservice.migration.LegacyValueParser.amount;
import static com.workshop.loanservice.migration.LegacyValueParser.date;
import static com.workshop.loanservice.migration.LegacyValueParser.decimal;
import static com.workshop.loanservice.migration.LegacyValueParser.expandCode;
import static com.workshop.loanservice.migration.LegacyValueParser.integer;
import static com.workshop.loanservice.migration.LegacyValueParser.requiredAmount;
import static com.workshop.loanservice.migration.LegacyValueParser.requiredCode;
import static com.workshop.loanservice.migration.LegacyValueParser.requiredDate;
import static com.workshop.loanservice.migration.LegacyValueParser.requiredDecimal;
import static com.workshop.loanservice.migration.LegacyValueParser.requiredInteger;
import static com.workshop.loanservice.migration.LegacyValueParser.requiredText;
import static com.workshop.loanservice.migration.LegacyValueParser.text;
import static com.workshop.loanservice.migration.LegacyValueParser.timestamp;

/**
 * Copies legacy CDW_* rows into the modern normalized tables.
 *
 * <ul>
 *   <li>Idempotent: rows whose natural key (external_id / code / account_number) already exists are skipped.</li>
 *   <li>Rows with malformed or missing required values are rejected and reported, never partially written.</li>
 *   <li>Rows whose parent (borrower, product, loan account) is missing in the modern schema are rejected.</li>
 *   <li>Amounts are copied as recorded; payment totals are never recalculated from their components.</li>
 * </ul>
 */
@Service
@SuppressWarnings("deprecation")
public class LegacyDataMigrationService {

    public static final String BORROWERS = "borrowers";
    public static final String LOAN_PRODUCTS = "loan_products";
    public static final String LOAN_ACCOUNTS = "loan_accounts";
    public static final String PAYMENTS = "payments";

    private static final Logger log = LoggerFactory.getLogger(LegacyDataMigrationService.class);

    private final LegacyBorrowerRepository legacyBorrowers;
    private final LegacyLoanProductRepository legacyProducts;
    private final LegacyLoanAccountRepository legacyAccounts;
    private final LegacyPaymentRepository legacyPayments;
    private final BorrowerRepository borrowers;
    private final LoanProductRepository products;
    private final LoanAccountRepository accounts;
    private final PaymentRepository payments;

    public LegacyDataMigrationService(LegacyBorrowerRepository legacyBorrowers,
                                      LegacyLoanProductRepository legacyProducts,
                                      LegacyLoanAccountRepository legacyAccounts,
                                      LegacyPaymentRepository legacyPayments,
                                      BorrowerRepository borrowers,
                                      LoanProductRepository products,
                                      LoanAccountRepository accounts,
                                      PaymentRepository payments) {
        this.legacyBorrowers = legacyBorrowers;
        this.legacyProducts = legacyProducts;
        this.legacyAccounts = legacyAccounts;
        this.legacyPayments = legacyPayments;
        this.borrowers = borrowers;
        this.products = products;
        this.accounts = accounts;
        this.payments = payments;
    }

    @Transactional
    public MigrationReport migrate() {
        MigrationReport report = new MigrationReport();
        migrateBorrowers(report);
        migrateProducts(report);
        migrateLoanAccounts(report);
        migratePayments(report);
        log.info("Legacy -> modern migration finished: {}", report);
        return report;
    }

    private void migrateBorrowers(MigrationReport report) {
        Map<String, Borrower> existing = indexBy(borrowers.findAll(), Borrower::getExternalId);
        List<LegacyBorrower> rows = legacyBorrowers.findAll();
        Set<String> ambiguous = ambiguousKeys(rows, LegacyBorrower::getBorrowerId);
        for (LegacyBorrower legacy : rows) {
            String key = text(legacy.getBorrowerId());
            if (ambiguous.contains(key)) {
                report.rejected(BORROWERS, String.valueOf(legacy.getBorrowerId()), ambiguousKeyMessage("BORR_ID"));
                continue;
            }
            if (key != null && existing.containsKey(key)) {
                report.skippedExisting(BORROWERS);
                continue;
            }
            try {
                Borrower b = new Borrower();
                b.setExternalId(requiredText("BORR_ID", legacy.getBorrowerId()));
                b.setFirstName(requiredText("BORR_FST_NM", legacy.getFirstName()));
                b.setLastName(requiredText("BORR_LST_NM", legacy.getLastName()));
                b.setMiddleInitial(text(legacy.getMiddleInitial()));
                b.setSsnHash(text(legacy.getSsnEncrypted()));
                b.setDateOfBirth(date("BORR_DOB_DT", legacy.getDateOfBirth()));
                b.setAddressLine1(text(legacy.getAddressLine1()));
                b.setAddressLine2(text(legacy.getAddressLine2()));
                b.setCity(text(legacy.getCity()));
                b.setState(text(legacy.getStateCode()));
                b.setZipCode(text(legacy.getZipCode()));
                b.setPhone(text(legacy.getPhoneNumber()));
                b.setEmail(text(legacy.getEmail()));
                b.setCreditScore(integer("BORR_CRDT_SCR", legacy.getCreditScore()));
                b.setEmploymentStatus(text(legacy.getEmploymentStatus()));
                b.setAnnualIncome(amount("BORR_ANN_INCM", legacy.getAnnualIncome(), 12, 2));
                b.setStatus(expandCode(legacy.getStatusCode(), LegacyCodes.BORROWER_STATUS));
                b.setCreatedAt(timestamp("BORR_CRET_DT", legacy.getCreatedDate()));
                b.setUpdatedAt(timestamp("BORR_UPDT_DT", legacy.getUpdatedDate()));
                existing.put(b.getExternalId(), borrowers.save(b));
                report.inserted(BORROWERS);
            } catch (MalformedLegacyValueException e) {
                report.rejected(BORROWERS, String.valueOf(legacy.getBorrowerId()), e.getMessage());
            }
        }
    }

    private void migrateProducts(MigrationReport report) {
        Map<String, LoanProduct> existing = indexBy(products.findAll(), LoanProduct::getCode);
        List<LegacyLoanProduct> rows = legacyProducts.findAll();
        Set<String> ambiguous = ambiguousKeys(rows, LegacyLoanProduct::getProductCode);
        for (LegacyLoanProduct legacy : rows) {
            String key = text(legacy.getProductCode());
            if (ambiguous.contains(key)) {
                report.rejected(LOAN_PRODUCTS, String.valueOf(legacy.getProductCode()), ambiguousKeyMessage("PROD_CD"));
                continue;
            }
            if (key != null && existing.containsKey(key)) {
                report.skippedExisting(LOAN_PRODUCTS);
                continue;
            }
            try {
                LoanProduct p = new LoanProduct();
                p.setCode(requiredText("PROD_CD", legacy.getProductCode()));
                p.setName(requiredText("PROD_DESC_TXT", legacy.getDescription()));
                p.setType(requiredText("PROD_TYP_CD", legacy.getTypeCode()));
                p.setTermMonths(requiredInteger("PROD_TERM_MOS", legacy.getTermMonths()));
                p.setRateType(requiredText("PROD_RT_TYP", legacy.getRateType()));
                p.setMinAmount(amount("PROD_MIN_AMT", legacy.getMinAmount(), 12, 2));
                p.setMaxAmount(amount("PROD_MAX_AMT", legacy.getMaxAmount(), 12, 2));
                p.setActive(activeFlag("PROD_STAT_CD", legacy.getStatusCode()));
                p.setEffectiveDate(date("PROD_EFF_DT", legacy.getEffectiveDate()));
                p.setExpirationDate(date("PROD_EXP_DT", legacy.getExpirationDate()));
                existing.put(p.getCode(), products.save(p));
                report.inserted(LOAN_PRODUCTS);
            } catch (MalformedLegacyValueException e) {
                report.rejected(LOAN_PRODUCTS, String.valueOf(legacy.getProductCode()), e.getMessage());
            }
        }
    }

    private void migrateLoanAccounts(MigrationReport report) {
        Map<String, Borrower> borrowerByExternalId = indexBy(borrowers.findAll(), Borrower::getExternalId);
        Map<String, LoanProduct> productByCode = indexBy(products.findAll(), LoanProduct::getCode);
        Map<String, LoanAccount> existing = indexBy(accounts.findAll(), LoanAccount::getAccountNumber);
        List<LegacyLoanAccount> rows = legacyAccounts.findAll();
        Set<String> ambiguous = ambiguousKeys(rows, LegacyLoanAccount::getLoanAccountNumber);
        for (LegacyLoanAccount legacy : rows) {
            String key = text(legacy.getLoanAccountNumber());
            if (ambiguous.contains(key)) {
                report.rejected(LOAN_ACCOUNTS, String.valueOf(legacy.getLoanAccountNumber()), ambiguousKeyMessage("LN_ACCT_NBR"));
                continue;
            }
            if (key != null && existing.containsKey(key)) {
                report.skippedExisting(LOAN_ACCOUNTS);
                continue;
            }
            try {
                LoanAccount a = new LoanAccount();
                a.setAccountNumber(requiredText("LN_ACCT_NBR", legacy.getLoanAccountNumber()));
                a.setBorrower(resolve(borrowerByExternalId, "BORR_ID", legacy.getBorrowerId(), "borrower"));
                a.setProduct(resolve(productByCode, "PROD_CD", legacy.getProductCode(), "loan product"));
                a.setOriginalAmount(requiredAmount("LN_ORIG_AMT", legacy.getOriginalAmount(), 12, 2));
                a.setCurrentBalance(requiredAmount("LN_CURR_BAL", legacy.getCurrentBalance(), 12, 2));
                a.setInterestRate(requiredDecimal("LN_INT_RT", legacy.getInterestRate(), 5, 3));
                a.setTermMonths(requiredInteger("LN_TERM_MOS", legacy.getTermMonths()));
                a.setMonthlyPayment(requiredAmount("LN_PMT_AMT", legacy.getMonthlyPayment(), 10, 2));
                a.setOriginationDate(requiredDate("LN_ORIG_DT", legacy.getOriginationDate()));
                a.setMaturityDate(requiredDate("LN_MAT_DT", legacy.getMaturityDate()));
                a.setFirstPaymentDate(date("LN_1ST_PMT_DT", legacy.getFirstPaymentDate()));
                a.setNextPaymentDate(date("LN_NXT_PMT_DT", legacy.getNextPaymentDate()));
                a.setStatus(expandCode(legacy.getStatusCode(), LegacyCodes.LOAN_STATUS));
                a.setDelinquencyDays(integer("LN_DLQ_DAYS", legacy.getDelinquencyDays()));
                a.setEscrowBalance(amount("LN_ESCROW_BAL", legacy.getEscrowBalance(), 10, 2));
                a.setLtvPercent(decimal("LN_LTV_PCT", legacy.getLtvPercent(), 5, 2));
                a.setPropertyAddress(text(legacy.getPropertyAddress()));
                a.setPropertyCity(text(legacy.getPropertyCity()));
                a.setPropertyState(text(legacy.getPropertyState()));
                a.setPropertyZip(text(legacy.getPropertyZip()));
                a.setPropertyType(expandCode(legacy.getPropertyType(), LegacyCodes.PROPERTY_TYPE));
                a.setAppraisedValue(amount("PROP_APRS_VAL", legacy.getAppraisedValue(), 12, 2));
                a.setCreatedAt(timestamp("LN_CRET_DT", legacy.getCreatedDate()));
                a.setUpdatedAt(timestamp("LN_UPDT_DT", legacy.getUpdatedDate()));
                existing.put(a.getAccountNumber(), accounts.save(a));
                report.inserted(LOAN_ACCOUNTS);
            } catch (MalformedLegacyValueException e) {
                report.rejected(LOAN_ACCOUNTS, String.valueOf(legacy.getLoanAccountNumber()), e.getMessage());
            }
        }
    }

    private void migratePayments(MigrationReport report) {
        Map<String, LoanAccount> accountByNumber = indexBy(accounts.findAll(), LoanAccount::getAccountNumber);
        Map<String, Payment> existing = indexBy(payments.findAll(), Payment::getExternalId);
        List<LegacyPayment> rows = legacyPayments.findAll();
        Set<String> ambiguous = ambiguousKeys(rows, LegacyPayment::getPaymentSequenceNumber);
        for (LegacyPayment legacy : rows) {
            String key = text(legacy.getPaymentSequenceNumber());
            if (ambiguous.contains(key)) {
                report.rejected(PAYMENTS, String.valueOf(legacy.getPaymentSequenceNumber()), ambiguousKeyMessage("PMT_SEQ_NBR"));
                continue;
            }
            if (key != null && existing.containsKey(key)) {
                report.skippedExisting(PAYMENTS);
                continue;
            }
            try {
                Payment p = new Payment();
                p.setExternalId(requiredText("PMT_SEQ_NBR", legacy.getPaymentSequenceNumber()));
                p.setLoanAccount(resolve(accountByNumber, "LN_ACCT_NBR", legacy.getLoanAccountNumber(), "loan account"));
                p.setPaymentDate(requiredDate("PMT_DT", legacy.getPaymentDate()));
                p.setTotalAmount(requiredAmount("PMT_AMT", legacy.getTotalAmount(), 10, 2));
                p.setPrincipalAmount(amount("PMT_PRIN_AMT", legacy.getPrincipalAmount(), 10, 2));
                p.setInterestAmount(amount("PMT_INT_AMT", legacy.getInterestAmount(), 10, 2));
                p.setEscrowAmount(amount("PMT_ESCROW_AMT", legacy.getEscrowAmount(), 10, 2));
                p.setLateFee(amount("PMT_LATE_FEE", legacy.getLateFee(), 10, 2));
                p.setType(requiredCode("PMT_TYP_CD", legacy.getTypeCode(), LegacyCodes.PAYMENT_TYPE));
                p.setStatus(requiredCode("PMT_STAT_CD", legacy.getStatusCode(), LegacyCodes.PAYMENT_STATUS));
                p.setReceivedDate(date("PMT_RECV_DT", legacy.getReceivedDate()));
                p.setProcessedDate(date("PMT_PROC_DT", legacy.getProcessedDate()));
                p.setCreatedAt(timestamp("PMT_CRET_DT", legacy.getCreatedDate()));
                p.setUpdatedAt(timestamp("PMT_UPDT_DT", legacy.getUpdatedDate()));
                existing.put(p.getExternalId(), payments.save(p));
                report.inserted(PAYMENTS);
            } catch (MalformedLegacyValueException e) {
                report.rejected(PAYMENTS, String.valueOf(legacy.getPaymentSequenceNumber()), e.getMessage());
            }
        }
    }

    private static <T> T resolve(Map<String, T> index, String column, String legacyKey, String what) {
        String key = requiredText(column, legacyKey);
        T parent = index.get(key);
        if (parent == null) {
            throw new MalformedLegacyValueException(column, legacyKey, "no migrated " + what + " with this key");
        }
        return parent;
    }

    /**
     * Legacy keys are trimmed before use, so distinct legacy keys such as "B-1" and "B-1 " would collapse
     * into one modern row. Such keys are rejected instead of merging two records.
     */
    private static <T> Set<String> ambiguousKeys(List<T> rows, Function<T, String> rawKey) {
        Map<String, Integer> counts = new HashMap<>();
        rows.forEach(r -> {
            String key = text(rawKey.apply(r));
            if (key != null) counts.merge(key, 1, Integer::sum);
        });
        Set<String> ambiguous = new HashSet<>();
        counts.forEach((key, count) -> {
            if (count > 1) ambiguous.add(key);
        });
        return ambiguous;
    }

    private static String ambiguousKeyMessage(String column) {
        return column + ": several legacy rows have this key once surrounding spaces are removed";
    }

    private static <T> Map<String, T> indexBy(Iterable<T> rows, Function<T, String> key) {
        Map<String, T> index = new HashMap<>();
        rows.forEach(r -> index.put(key.apply(r), r));
        return index;
    }
}
