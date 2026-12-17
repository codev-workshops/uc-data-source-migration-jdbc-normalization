package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.legacy.LegacyBorrower;
import com.workshop.loanservice.entity.legacy.LegacyLoanAccount;
import com.workshop.loanservice.entity.legacy.LegacyLoanProduct;
import com.workshop.loanservice.entity.legacy.LegacyPayment;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanProduct;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.repository.legacy.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.legacy.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.legacy.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.legacy.LegacyPaymentRepository;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.LoanProductRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static com.workshop.loanservice.migration.LegacyValueParser.amount;
import static com.workshop.loanservice.migration.LegacyValueParser.date;
import static com.workshop.loanservice.migration.LegacyValueParser.decimal;
import static com.workshop.loanservice.migration.LegacyValueParser.integer;
import static com.workshop.loanservice.migration.LegacyValueParser.required;
import static com.workshop.loanservice.migration.LegacyValueParser.text;
import static com.workshop.loanservice.migration.LegacyValueParser.timestamp;

/**
 * Copies legacy CDW rows into the modern schema, converting types and resolving
 * foreign keys per {@code data/mappings/column_mappings.md}.
 * <p>
 * Idempotent: rows whose natural key already exists in the modern schema are skipped.
 * Rows with malformed or unresolvable data are reported and skipped, never partially written.
 * Legacy rows are processed in {@code findAll()} order so modern IDs follow legacy row order.
 */
@Service
public class LegacyToModernMigrator {

    static final String BORROWERS = "borrowers";
    static final String LOAN_PRODUCTS = "loan_products";
    static final String LOAN_ACCOUNTS = "loan_accounts";
    static final String PAYMENTS = "payments";

    private final LegacyBorrowerRepository legacyBorrowerRepository;
    private final LegacyLoanProductRepository legacyLoanProductRepository;
    private final LegacyLoanAccountRepository legacyLoanAccountRepository;
    private final LegacyPaymentRepository legacyPaymentRepository;
    private final BorrowerRepository borrowerRepository;
    private final LoanProductRepository loanProductRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    public LegacyToModernMigrator(LegacyBorrowerRepository legacyBorrowerRepository,
                                  LegacyLoanProductRepository legacyLoanProductRepository,
                                  LegacyLoanAccountRepository legacyLoanAccountRepository,
                                  LegacyPaymentRepository legacyPaymentRepository,
                                  BorrowerRepository borrowerRepository,
                                  LoanProductRepository loanProductRepository,
                                  LoanAccountRepository loanAccountRepository,
                                  PaymentRepository paymentRepository) {
        this.legacyBorrowerRepository = legacyBorrowerRepository;
        this.legacyLoanProductRepository = legacyLoanProductRepository;
        this.legacyLoanAccountRepository = legacyLoanAccountRepository;
        this.legacyPaymentRepository = legacyPaymentRepository;
        this.borrowerRepository = borrowerRepository;
        this.loanProductRepository = loanProductRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
    }

    @Transactional
    public MigrationReport migrate() {
        MigrationReport report = new MigrationReport();

        List<LegacyLoanProduct> legacyProducts = legacyLoanProductRepository.findAll();
        List<LegacyBorrower> legacyBorrowers = legacyBorrowerRepository.findAll();
        List<LegacyLoanAccount> legacyAccounts = legacyLoanAccountRepository.findAll();
        List<LegacyPayment> legacyPayments = legacyPaymentRepository.findAll();

        migrateTable(report.table(LOAN_PRODUCTS), legacyProducts, LegacyLoanProduct::getProductCode,
                code -> loanProductRepository.findByCode(code).isPresent(),
                legacy -> loanProductRepository.save(toLoanProduct(legacy)));
        migrateTable(report.table(BORROWERS), legacyBorrowers, LegacyBorrower::getBorrowerId,
                id -> borrowerRepository.findByExternalId(id).isPresent(),
                legacy -> borrowerRepository.save(toBorrower(legacy)));
        migrateTable(report.table(LOAN_ACCOUNTS), legacyAccounts, LegacyLoanAccount::getLoanAccountNumber,
                number -> loanAccountRepository.findByAccountNumber(number).isPresent(),
                legacy -> loanAccountRepository.save(toLoanAccount(legacy)));
        migrateTable(report.table(PAYMENTS), legacyPayments, LegacyPayment::getPaymentSequenceNumber,
                paymentRepository::existsByExternalId,
                legacy -> paymentRepository.save(toPayment(legacy)));

        reconcileCount(report, LOAN_PRODUCTS, legacyProducts.size(), loanProductRepository.count());
        reconcileCount(report, BORROWERS, legacyBorrowers.size(), borrowerRepository.count());
        reconcileCount(report, LOAN_ACCOUNTS, legacyAccounts.size(), loanAccountRepository.count());
        reconcileCount(report, PAYMENTS, legacyPayments.size(), paymentRepository.count());
        reconcileSum(report, "loan_accounts.original_amount",
                legacySum(legacyAccounts, LegacyLoanAccount::getOriginalAmount),
                loanAccountRepository.sumOriginalAmount());
        reconcileSum(report, "loan_accounts.current_balance",
                legacySum(legacyAccounts, LegacyLoanAccount::getCurrentBalance),
                loanAccountRepository.sumCurrentBalance());
        reconcileSum(report, "payments.total_amount",
                legacySum(legacyPayments, LegacyPayment::getTotalAmount),
                paymentRepository.sumTotalAmount());

        return report;
    }

    private <L> void migrateTable(MigrationReport.TableResult result, List<L> legacyRows,
                                  Function<L, String> legacyId, Predicate<String> alreadyMigrated,
                                  Consumer<L> migrateRow) {
        for (L legacy : legacyRows) {
            result.recordLegacyRow();
            String id = text(legacyId.apply(legacy));
            if (alreadyMigrated.test(id)) {
                result.recordDuplicate();
                continue;
            }
            try {
                migrateRow.accept(legacy);
                result.recordMigrated();
            } catch (LegacyDataException e) {
                result.recordFailure(id, e.getMessage());
            }
        }
    }

    private LoanProduct toLoanProduct(LegacyLoanProduct legacy) {
        LoanProduct product = new LoanProduct();
        product.setCode(required("PROD_CD", text(legacy.getProductCode())));
        product.setName(required("PROD_DESC_TXT", text(legacy.getDescription())));
        product.setType(required("PROD_TYP_CD", text(legacy.getTypeCode())));
        product.setTermMonths(required("PROD_TERM_MOS", integer("PROD_TERM_MOS", legacy.getTermMonths())));
        product.setRateType(required("PROD_RT_TYP", text(legacy.getRateType())));
        product.setMinAmount(amount("PROD_MIN_AMT", legacy.getMinAmount(), 12, 2));
        product.setMaxAmount(amount("PROD_MAX_AMT", legacy.getMaxAmount(), 12, 2));
        product.setActive(LegacyValueParser.productActive("PROD_STAT_CD", legacy.getStatusCode()));
        product.setEffectiveDate(date("PROD_EFF_DT", legacy.getEffectiveDate()));
        product.setExpirationDate(date("PROD_EXP_DT", legacy.getExpirationDate()));
        return product;
    }

    private Borrower toBorrower(LegacyBorrower legacy) {
        Borrower borrower = new Borrower();
        borrower.setExternalId(required("BORR_ID", text(legacy.getBorrowerId())));
        borrower.setFirstName(required("BORR_FST_NM", text(legacy.getFirstName())));
        borrower.setLastName(required("BORR_LST_NM", text(legacy.getLastName())));
        borrower.setMiddleInitial(text(legacy.getMiddleInitial()));
        borrower.setSsnHash(text(legacy.getSsnEncrypted()));
        borrower.setDateOfBirth(date("BORR_DOB_DT", legacy.getDateOfBirth()));
        borrower.setAddressLine1(text(legacy.getAddressLine1()));
        borrower.setAddressLine2(text(legacy.getAddressLine2()));
        borrower.setCity(text(legacy.getCity()));
        borrower.setState(text(legacy.getStateCode()));
        borrower.setZipCode(text(legacy.getZipCode()));
        borrower.setPhone(text(legacy.getPhoneNumber()));
        borrower.setEmail(text(legacy.getEmail()));
        borrower.setCreditScore(integer("BORR_CRDT_SCR", legacy.getCreditScore()));
        borrower.setEmploymentStatus(text(legacy.getEmploymentStatus()));
        borrower.setAnnualIncome(amount("BORR_ANN_INCM", legacy.getAnnualIncome(), 12, 2));
        borrower.setStatus(LegacyValueParser.borrowerStatus("BORR_STAT_CD", legacy.getStatusCode()));
        borrower.setCreatedAt(timestamp("BORR_CRET_DT", legacy.getCreatedDate()));
        borrower.setUpdatedAt(timestamp("BORR_UPDT_DT", legacy.getUpdatedDate()));
        return borrower;
    }

    private LoanAccount toLoanAccount(LegacyLoanAccount legacy) {
        LoanAccount account = new LoanAccount();
        account.setAccountNumber(required("LN_ACCT_NBR", text(legacy.getLoanAccountNumber())));
        account.setBorrower(borrowerRepository.findByExternalId(text(legacy.getBorrowerId()))
                .orElseThrow(() -> new LegacyDataException("BORR_ID", legacy.getBorrowerId(),
                        "no borrower with this id in CDW_BORR_MSTR")));
        account.setProduct(loanProductRepository.findByCode(text(legacy.getProductCode()))
                .orElseThrow(() -> new LegacyDataException("PROD_CD", legacy.getProductCode(),
                        "no product with this code in CDW_LN_PROD")));
        account.setOriginalAmount(required("LN_ORIG_AMT", amount("LN_ORIG_AMT", legacy.getOriginalAmount(), 12, 2)));
        account.setCurrentBalance(required("LN_CURR_BAL", amount("LN_CURR_BAL", legacy.getCurrentBalance(), 12, 2)));
        account.setInterestRate(required("LN_INT_RT", decimal("LN_INT_RT", legacy.getInterestRate(), 5, 3)));
        account.setTermMonths(required("LN_TERM_MOS", integer("LN_TERM_MOS", legacy.getTermMonths())));
        account.setMonthlyPayment(required("LN_PMT_AMT", amount("LN_PMT_AMT", legacy.getMonthlyPayment(), 10, 2)));
        account.setOriginationDate(required("LN_ORIG_DT", date("LN_ORIG_DT", legacy.getOriginationDate())));
        account.setMaturityDate(required("LN_MAT_DT", date("LN_MAT_DT", legacy.getMaturityDate())));
        account.setFirstPaymentDate(date("LN_1ST_PMT_DT", legacy.getFirstPaymentDate()));
        account.setNextPaymentDate(date("LN_NXT_PMT_DT", legacy.getNextPaymentDate()));
        account.setStatus(LegacyValueParser.loanStatus("LN_STAT_CD", legacy.getStatusCode()));
        account.setDelinquencyDays(integer("LN_DLQ_DAYS", legacy.getDelinquencyDays()));
        account.setEscrowBalance(amount("LN_ESCROW_BAL", legacy.getEscrowBalance(), 10, 2));
        account.setLtvPercent(decimal("LN_LTV_PCT", legacy.getLtvPercent(), 5, 2));
        account.setPropertyAddress(text(legacy.getPropertyAddress()));
        account.setPropertyCity(text(legacy.getPropertyCity()));
        account.setPropertyState(text(legacy.getPropertyState()));
        account.setPropertyZip(text(legacy.getPropertyZip()));
        account.setPropertyType(LegacyValueParser.propertyType(legacy.getPropertyType()));
        account.setAppraisedValue(amount("PROP_APRS_VAL", legacy.getAppraisedValue(), 12, 2));
        account.setCreatedAt(timestamp("LN_CRET_DT", legacy.getCreatedDate()));
        account.setUpdatedAt(timestamp("LN_UPDT_DT", legacy.getUpdatedDate()));
        return account;
    }

    private Payment toPayment(LegacyPayment legacy) {
        Payment payment = new Payment();
        payment.setExternalId(required("PMT_SEQ_NBR", text(legacy.getPaymentSequenceNumber())));
        payment.setLoanAccount(loanAccountRepository.findByAccountNumber(text(legacy.getLoanAccountNumber()))
                .orElseThrow(() -> new LegacyDataException("LN_ACCT_NBR", legacy.getLoanAccountNumber(),
                        "no migrated loan account with this number")));
        payment.setPaymentDate(required("PMT_DT", date("PMT_DT", legacy.getPaymentDate())));
        payment.setTotalAmount(required("PMT_AMT", amount("PMT_AMT", legacy.getTotalAmount(), 10, 2)));
        payment.setPrincipalAmount(amount("PMT_PRIN_AMT", legacy.getPrincipalAmount(), 10, 2));
        payment.setInterestAmount(amount("PMT_INT_AMT", legacy.getInterestAmount(), 10, 2));
        payment.setEscrowAmount(amount("PMT_ESCROW_AMT", legacy.getEscrowAmount(), 10, 2));
        payment.setLateFee(amount("PMT_LATE_FEE", legacy.getLateFee(), 10, 2));
        payment.setType(required("PMT_TYP_CD", LegacyValueParser.paymentType("PMT_TYP_CD", legacy.getTypeCode())));
        payment.setStatus(required("PMT_STAT_CD", LegacyValueParser.paymentStatus("PMT_STAT_CD", legacy.getStatusCode())));
        payment.setReceivedDate(date("PMT_RECV_DT", legacy.getReceivedDate()));
        payment.setProcessedDate(date("PMT_PROC_DT", legacy.getProcessedDate()));
        payment.setCreatedAt(timestamp("PMT_CRET_DT", legacy.getCreatedDate()));
        payment.setUpdatedAt(timestamp("PMT_UPDT_DT", legacy.getUpdatedDate()));
        return payment;
    }

    private static void reconcileCount(MigrationReport report, String table, long legacyRows, long modernRows) {
        if (legacyRows != modernRows) {
            report.addDiscrepancy(table + " row count: legacy=" + legacyRows + " modern=" + modernRows);
        }
    }

    private static void reconcileSum(MigrationReport report, String column, BigDecimal legacySum, BigDecimal modernSum) {
        if (legacySum.compareTo(modernSum) != 0) {
            report.addDiscrepancy(column + " sum: legacy=" + legacySum.toPlainString()
                    + " modern=" + modernSum.toPlainString());
        }
    }

    private static <L> BigDecimal legacySum(List<L> rows, Function<L, String> column) {
        BigDecimal sum = BigDecimal.ZERO;
        for (L row : rows) {
            try {
                BigDecimal value = amount("sum", column.apply(row));
                if (value != null) sum = sum.add(value);
            } catch (LegacyDataException ignored) {
                // Unparseable rows are already reported as failures and surface as a sum mismatch.
            }
        }
        return sum;
    }
}
