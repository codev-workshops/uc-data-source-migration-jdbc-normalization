package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.workshop.loanservice.migration.LegacyValueParser.amount;
import static com.workshop.loanservice.migration.LegacyValueParser.borrowerStatus;
import static com.workshop.loanservice.migration.LegacyValueParser.date;
import static com.workshop.loanservice.migration.LegacyValueParser.integer;
import static com.workshop.loanservice.migration.LegacyValueParser.loanStatus;
import static com.workshop.loanservice.migration.LegacyValueParser.paymentStatus;
import static com.workshop.loanservice.migration.LegacyValueParser.paymentType;
import static com.workshop.loanservice.migration.LegacyValueParser.productActive;
import static com.workshop.loanservice.migration.LegacyValueParser.propertyType;
import static com.workshop.loanservice.migration.LegacyValueParser.required;
import static com.workshop.loanservice.migration.LegacyValueParser.text;
import static com.workshop.loanservice.migration.LegacyValueParser.timestamp;

/**
 * Copies the legacy CDW_* tables into the normalized modern tables.
 * <p>
 * Order: borrowers → loan_products → loan_accounts → payments, so foreign keys can be resolved
 * via borrowers.external_id, loan_products.code and loan_accounts.account_number.
 * Rows that already exist in the modern schema are skipped, so the migration is re-runnable.
 * Rows with malformed or unresolvable data are skipped and recorded in the {@link MigrationReport}.
 */
@Service
public class DataMigrationService {

    public static final String BORROWERS = "borrowers";
    public static final String LOAN_PRODUCTS = "loan_products";
    public static final String LOAN_ACCOUNTS = "loan_accounts";
    public static final String PAYMENTS = "payments";

    private static final Logger log = LoggerFactory.getLogger(DataMigrationService.class);

    private final JdbcTemplate jdbcTemplate;
    private final BorrowerRepository borrowerRepository;
    private final LoanProductRepository loanProductRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    public DataMigrationService(JdbcTemplate jdbcTemplate,
                                BorrowerRepository borrowerRepository,
                                LoanProductRepository loanProductRepository,
                                LoanAccountRepository loanAccountRepository,
                                PaymentRepository paymentRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.borrowerRepository = borrowerRepository;
        this.loanProductRepository = loanProductRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
    }

    @Transactional
    public MigrationReport migrate() {
        MigrationReport report = new MigrationReport();
        migrateBorrowers(report);
        migrateLoanProducts(report);
        migrateLoanAccounts(report);
        migratePayments(report);
        log.info("Legacy → modern data migration finished. {}", report);
        return report;
    }

    private void migrateBorrowers(MigrationReport report) {
        forEachLegacyRow("SELECT * FROM CDW_BORR_MSTR", BORROWERS, "BORR_ID", report, row -> {
            String externalId = required("BORR_ID", text(row.get("BORR_ID")));
            if (borrowerRepository.existsByExternalId(externalId)) {
                report.recordDuplicate(BORROWERS);
                return;
            }
            Borrower b = new Borrower();
            b.setExternalId(externalId);
            b.setFirstName(required("BORR_FST_NM", text(row.get("BORR_FST_NM"))));
            b.setLastName(required("BORR_LST_NM", text(row.get("BORR_LST_NM"))));
            b.setMiddleInitial(text(row.get("BORR_MID_INIT")));
            b.setSsnHash(text(row.get("BORR_SSN_ENCR")));
            b.setDateOfBirth(date("BORR_DOB_DT", row.get("BORR_DOB_DT")));
            b.setAddressLine1(text(row.get("BORR_ADDR_LN1")));
            b.setAddressLine2(text(row.get("BORR_ADDR_LN2")));
            b.setCity(text(row.get("BORR_CTY_NM")));
            b.setState(text(row.get("BORR_ST_CD")));
            b.setZipCode(text(row.get("BORR_ZIP_CD")));
            b.setPhone(text(row.get("BORR_PH_NBR")));
            b.setEmail(text(row.get("BORR_EMAIL_ADDR")));
            b.setCreditScore(integer("BORR_CRDT_SCR", row.get("BORR_CRDT_SCR")));
            b.setEmploymentStatus(text(row.get("BORR_EMP_STAT")));
            b.setAnnualIncome(amount("BORR_ANN_INCM", row.get("BORR_ANN_INCM")));
            b.setCreatedAt(timestamp("BORR_CRET_DT", row.get("BORR_CRET_DT")));
            b.setUpdatedAt(timestamp("BORR_UPDT_DT", row.get("BORR_UPDT_DT")));
            String status = borrowerStatus("BORR_STAT_CD", row.get("BORR_STAT_CD"));
            b.setStatus(status != null ? status : "ACTIVE");
            borrowerRepository.save(b);
            report.recordMigrated(BORROWERS);
        });
    }

    private void migrateLoanProducts(MigrationReport report) {
        forEachLegacyRow("SELECT * FROM CDW_LN_PROD", LOAN_PRODUCTS, "PROD_CD", report, row -> {
            String code = required("PROD_CD", text(row.get("PROD_CD")));
            if (loanProductRepository.existsByCode(code)) {
                report.recordDuplicate(LOAN_PRODUCTS);
                return;
            }
            LoanProduct p = new LoanProduct();
            p.setCode(code);
            p.setName(required("PROD_DESC_TXT", text(row.get("PROD_DESC_TXT"))));
            p.setType(required("PROD_TYP_CD", text(row.get("PROD_TYP_CD"))));
            p.setTermMonths(required("PROD_TERM_MOS", integer("PROD_TERM_MOS", row.get("PROD_TERM_MOS"))));
            p.setRateType(required("PROD_RT_TYP", text(row.get("PROD_RT_TYP"))));
            p.setMinAmount(amount("PROD_MIN_AMT", row.get("PROD_MIN_AMT")));
            p.setMaxAmount(amount("PROD_MAX_AMT", row.get("PROD_MAX_AMT")));
            Boolean active = productActive("PROD_STAT_CD", row.get("PROD_STAT_CD"));
            p.setActive(active != null ? active : Boolean.TRUE);
            p.setEffectiveDate(date("PROD_EFF_DT", row.get("PROD_EFF_DT")));
            p.setExpirationDate(date("PROD_EXP_DT", row.get("PROD_EXP_DT")));
            loanProductRepository.save(p);
            report.recordMigrated(LOAN_PRODUCTS);
        });
    }

    private void migrateLoanAccounts(MigrationReport report) {
        Map<String, Borrower> borrowers = index(borrowerRepository.findAll(), Borrower::getExternalId);
        Map<String, LoanProduct> products = index(loanProductRepository.findAll(), LoanProduct::getCode);

        forEachLegacyRow("SELECT * FROM CDW_LN_ACCT", LOAN_ACCOUNTS, "LN_ACCT_NBR", report, row -> {
            String accountNumber = required("LN_ACCT_NBR", text(row.get("LN_ACCT_NBR")));
            if (loanAccountRepository.existsByAccountNumber(accountNumber)) {
                report.recordDuplicate(LOAN_ACCOUNTS);
                return;
            }
            Borrower borrower = resolve(borrowers, "BORR_ID", row.get("BORR_ID"), "borrowers.external_id");
            LoanProduct product = resolve(products, "PROD_CD", row.get("PROD_CD"), "loan_products.code");

            LoanAccount a = new LoanAccount();
            a.setAccountNumber(accountNumber);
            a.setBorrower(borrower);
            a.setProduct(product);
            a.setOriginalAmount(required("LN_ORIG_AMT", amount("LN_ORIG_AMT", row.get("LN_ORIG_AMT"))));
            a.setCurrentBalance(required("LN_CURR_BAL", amount("LN_CURR_BAL", row.get("LN_CURR_BAL"))));
            a.setInterestRate(required("LN_INT_RT", amount("LN_INT_RT", row.get("LN_INT_RT"))));
            a.setTermMonths(required("LN_TERM_MOS", integer("LN_TERM_MOS", row.get("LN_TERM_MOS"))));
            a.setMonthlyPayment(required("LN_PMT_AMT", amount("LN_PMT_AMT", row.get("LN_PMT_AMT"))));
            a.setOriginationDate(required("LN_ORIG_DT", date("LN_ORIG_DT", row.get("LN_ORIG_DT"))));
            a.setMaturityDate(required("LN_MAT_DT", date("LN_MAT_DT", row.get("LN_MAT_DT"))));
            a.setFirstPaymentDate(date("LN_1ST_PMT_DT", row.get("LN_1ST_PMT_DT")));
            a.setNextPaymentDate(date("LN_NXT_PMT_DT", row.get("LN_NXT_PMT_DT")));
            String status = loanStatus("LN_STAT_CD", row.get("LN_STAT_CD"));
            a.setStatus(status != null ? status : "ACTIVE");
            Integer delinquency = integer("LN_DLQ_DAYS", row.get("LN_DLQ_DAYS"));
            a.setDelinquencyDays(delinquency != null ? delinquency : 0);
            a.setEscrowBalance(amount("LN_ESCROW_BAL", row.get("LN_ESCROW_BAL")));
            a.setLtvPercent(amount("LN_LTV_PCT", row.get("LN_LTV_PCT")));
            a.setPropertyAddress(text(row.get("PROP_ADDR_LN1")));
            a.setPropertyCity(text(row.get("PROP_CTY_NM")));
            a.setPropertyState(text(row.get("PROP_ST_CD")));
            a.setPropertyZip(text(row.get("PROP_ZIP_CD")));
            a.setPropertyType(propertyType("PROP_TYP_CD", row.get("PROP_TYP_CD")));
            a.setAppraisedValue(amount("PROP_APRS_VAL", row.get("PROP_APRS_VAL")));
            a.setCreatedAt(timestamp("LN_CRET_DT", row.get("LN_CRET_DT")));
            a.setUpdatedAt(timestamp("LN_UPDT_DT", row.get("LN_UPDT_DT")));
            loanAccountRepository.save(a);
            report.recordMigrated(LOAN_ACCOUNTS);
        });
    }

    private void migratePayments(MigrationReport report) {
        Map<String, LoanAccount> accounts = index(loanAccountRepository.findAll(), LoanAccount::getAccountNumber);

        forEachLegacyRow("SELECT * FROM CDW_PMT_HIST", PAYMENTS, "PMT_SEQ_NBR", report, row -> {
            String externalId = required("PMT_SEQ_NBR", text(row.get("PMT_SEQ_NBR")));
            if (paymentRepository.existsByExternalId(externalId)) {
                report.recordDuplicate(PAYMENTS);
                return;
            }
            Payment p = new Payment();
            p.setExternalId(externalId);
            p.setLoanAccount(resolve(accounts, "LN_ACCT_NBR", row.get("LN_ACCT_NBR"), "loan_accounts.account_number"));
            p.setPaymentDate(required("PMT_DT", date("PMT_DT", row.get("PMT_DT"))));
            p.setTotalAmount(required("PMT_AMT", amount("PMT_AMT", row.get("PMT_AMT"))));
            p.setPrincipalAmount(amount("PMT_PRIN_AMT", row.get("PMT_PRIN_AMT")));
            p.setInterestAmount(amount("PMT_INT_AMT", row.get("PMT_INT_AMT")));
            p.setEscrowAmount(amount("PMT_ESCROW_AMT", row.get("PMT_ESCROW_AMT")));
            p.setLateFee(amount("PMT_LATE_FEE", row.get("PMT_LATE_FEE")));
            p.setType(required("PMT_TYP_CD", paymentType("PMT_TYP_CD", row.get("PMT_TYP_CD"))));
            p.setStatus(required("PMT_STAT_CD", paymentStatus("PMT_STAT_CD", row.get("PMT_STAT_CD"))));
            p.setReceivedDate(date("PMT_RECV_DT", row.get("PMT_RECV_DT")));
            p.setProcessedDate(date("PMT_PROC_DT", row.get("PMT_PROC_DT")));
            p.setCreatedAt(timestamp("PMT_CRET_DT", row.get("PMT_CRET_DT")));
            p.setUpdatedAt(timestamp("PMT_UPDT_DT", row.get("PMT_UPDT_DT")));
            paymentRepository.save(p);
            report.recordMigrated(PAYMENTS);
        });
    }

    private void forEachLegacyRow(String sql, String table, String keyColumn,
                                  MigrationReport report, Consumer<Map<String, String>> handler) {
        List<Map<String, String>> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, String> row = new HashMap<>();
            int columns = rs.getMetaData().getColumnCount();
            for (int i = 1; i <= columns; i++) {
                row.put(rs.getMetaData().getColumnLabel(i).toUpperCase(), rs.getString(i));
            }
            return row;
        });
        for (Map<String, String> row : rows) {
            report.recordRead(table);
            String key = row.get(keyColumn);
            try {
                handler.accept(row);
            } catch (IllegalArgumentException e) {
                log.warn("Skipping legacy row {}={} for {}: {}", keyColumn, key, table, e.getMessage());
                report.recordError(table, keyColumn + "=" + key, e.getMessage());
            }
        }
    }

    private static <T> T resolve(Map<String, T> index, String column, String legacyKey, String target) {
        String key = text(legacyKey);
        T value = key == null ? null : index.get(key);
        if (value == null) {
            throw new IllegalArgumentException(column + " '" + legacyKey + "' does not match any " + target);
        }
        return value;
    }

    private static <T> Map<String, T> index(List<T> entities, Function<T, String> key) {
        Map<String, T> map = new HashMap<>();
        entities.forEach(e -> map.put(key.apply(e), e));
        return map;
    }
}
