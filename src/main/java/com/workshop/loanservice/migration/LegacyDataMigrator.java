package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.entity.PropertyInfo;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Component
public class LegacyDataMigrator implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyDataMigrator.class);

    public static final String TABLE_BORROWERS = "CDW_BORR_MSTR";
    public static final String TABLE_PRODUCTS = "CDW_LN_PROD";
    public static final String TABLE_LOANS = "CDW_LN_ACCT";
    public static final String TABLE_PAYMENTS = "CDW_PMT_HIST";

    private final JdbcTemplate jdbcTemplate;
    private final BorrowerRepository borrowerRepository;
    private final LoanProductRepository loanProductRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;
    private final boolean etlEnabled;

    public LegacyDataMigrator(JdbcTemplate jdbcTemplate,
                              BorrowerRepository borrowerRepository,
                              LoanProductRepository loanProductRepository,
                              LoanAccountRepository loanAccountRepository,
                              PaymentRepository paymentRepository,
                              @Value("${migration.etl.enabled:false}") boolean etlEnabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.borrowerRepository = borrowerRepository;
        this.loanProductRepository = loanProductRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
        this.etlEnabled = etlEnabled;
    }

    @Override
    public void run(String... args) {
        if (!etlEnabled) {
            return;
        }
        MigrationReport report = migrate();
        log.info("ETL migration complete: {}", report);
    }

    public MigrationReport migrate() {
        ProfileReport profile = profileLegacyData();
        log.info("Pre-ETL profile: {}", profile);

        Map<String, TableStats> stats = new LinkedHashMap<>();
        stats.put(TABLE_BORROWERS, migrateBorrowers());
        stats.put(TABLE_PRODUCTS, migrateLoanProducts());
        stats.put(TABLE_LOANS, migrateLoanAccounts());
        stats.put(TABLE_PAYMENTS, migratePayments());

        return new MigrationReport(profile, stats);
    }

    public ProfileReport profileLegacyData() {
        int blanks = 0;
        int unparseable = 0;

        // Profile borrowers
        List<Map<String, Object>> borrowers = jdbcTemplate.queryForList("SELECT * FROM CDW_BORR_MSTR");
        for (Map<String, Object> row : borrowers) {
            if (isBlank(str(row, "BORR_ID")) || isBlank(str(row, "BORR_FST_NM")) || isBlank(str(row, "BORR_LST_NM"))) {
                blanks++;
            }
            if (!isParseable(() -> LegacyValueParser.parseDateStrict(str(row, "BORR_DOB_DT"), "BORR_DOB_DT", false))
                    || !isParseable(() -> LegacyValueParser.parseIntegerStrict(str(row, "BORR_CRDT_SCR"), "BORR_CRDT_SCR", false))
                    || !isParseable(() -> LegacyValueParser.parseAmountStrict(str(row, "BORR_ANN_INCM"), "BORR_ANN_INCM", false))) {
                unparseable++;
            }
        }

        // Profile loans
        List<Map<String, Object>> loans = jdbcTemplate.queryForList("SELECT * FROM CDW_LN_ACCT");
        for (Map<String, Object> row : loans) {
            if (isBlank(str(row, "LN_ACCT_NBR")) || isBlank(str(row, "BORR_ID")) || isBlank(str(row, "PROD_CD"))) {
                blanks++;
            }
            if (!isParseable(() -> LegacyValueParser.parseAmountStrict(str(row, "LN_ORIG_AMT"), "LN_ORIG_AMT", true))
                    || !isParseable(() -> LegacyValueParser.parseAmountStrict(str(row, "LN_CURR_BAL"), "LN_CURR_BAL", true))
                    || !isParseable(() -> LegacyValueParser.parseDecimalStrict(str(row, "LN_INT_RT"), "LN_INT_RT", true))
                    || !isParseable(() -> LegacyValueParser.parseDateStrict(str(row, "LN_ORIG_DT"), "LN_ORIG_DT", true))
                    || !isParseable(() -> LegacyValueParser.expandLoanStatusStrict(str(row, "LN_STAT_CD"), "LN_STAT_CD"))) {
                unparseable++;
            }
        }

        // Profile payments
        List<Map<String, Object>> payments = jdbcTemplate.queryForList("SELECT * FROM CDW_PMT_HIST");
        for (Map<String, Object> row : payments) {
            if (isBlank(str(row, "PMT_SEQ_NBR")) || isBlank(str(row, "LN_ACCT_NBR"))) {
                blanks++;
            }
            if (!isParseable(() -> LegacyValueParser.parseDateStrict(str(row, "PMT_DT"), "PMT_DT", true))
                    || !isParseable(() -> LegacyValueParser.parseAmountStrict(str(row, "PMT_AMT"), "PMT_AMT", true))
                    || !isParseable(() -> LegacyValueParser.expandPaymentTypeStrict(str(row, "PMT_TYP_CD"), "PMT_TYP_CD"))
                    || !isParseable(() -> LegacyValueParser.expandPaymentStatusStrict(str(row, "PMT_STAT_CD"), "PMT_STAT_CD"))) {
                unparseable++;
            }
        }

        int duplicateBorrowers = countQuery(
                "SELECT COUNT(*) FROM (SELECT BORR_ID FROM CDW_BORR_MSTR GROUP BY BORR_ID HAVING COUNT(*) > 1) t");
        int duplicateLoans = countQuery(
                "SELECT COUNT(*) FROM (SELECT LN_ACCT_NBR FROM CDW_LN_ACCT GROUP BY LN_ACCT_NBR HAVING COUNT(*) > 1) t");
        int duplicatePayments = countQuery(
                "SELECT COUNT(*) FROM (SELECT PMT_SEQ_NBR FROM CDW_PMT_HIST GROUP BY PMT_SEQ_NBR HAVING COUNT(*) > 1) t");
        int duplicates = duplicateBorrowers + duplicateLoans + duplicatePayments;

        int orphanLoanBorrowers = countQuery(
                "SELECT COUNT(*) FROM CDW_LN_ACCT a WHERE NOT EXISTS (SELECT 1 FROM CDW_BORR_MSTR b WHERE b.BORR_ID = a.BORR_ID)");
        int orphanLoanProducts = countQuery(
                "SELECT COUNT(*) FROM CDW_LN_ACCT a WHERE NOT EXISTS (SELECT 1 FROM CDW_LN_PROD p WHERE p.PROD_CD = a.PROD_CD)");
        int orphanPayments = countQuery(
                "SELECT COUNT(*) FROM CDW_PMT_HIST p WHERE NOT EXISTS (SELECT 1 FROM CDW_LN_ACCT a WHERE a.LN_ACCT_NBR = p.LN_ACCT_NBR)");
        int orphans = orphanLoanBorrowers + orphanLoanProducts + orphanPayments;

        return new ProfileReport(blanks, unparseable, duplicates, orphans);
    }

    private TableStats migrateBorrowers() {
        LocalDate lastWatermark = getLastWatermark(TABLE_BORROWERS);
        LocalDate maxWatermark = lastWatermark;
        int inserted = 0;
        int updated = 0;
        int rejected = 0;
        int skipped = 0;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM CDW_BORR_MSTR");
        for (Map<String, Object> row : rows) {
            String legacyPk = str(row, "BORR_ID");
            try {
                if (isBlank(legacyPk)) {
                    throw new LegacyParseException("BORR_ID", legacyPk, "Primary key BORR_ID is blank");
                }
                LocalDate cretDt = LegacyValueParser.parseDateStrict(str(row, "BORR_CRET_DT"), "BORR_CRET_DT", false);
                LocalDate updtDt = LegacyValueParser.parseDateStrict(str(row, "BORR_UPDT_DT"), "BORR_UPDT_DT", false);
                LocalDate rowWatermark = maxDate(cretDt, updtDt);

                if (lastWatermark != null && rowWatermark != null && !rowWatermark.isAfter(lastWatermark)) {
                    skipped++;
                    continue;
                }

                String firstName = requireNonBlank(str(row, "BORR_FST_NM"), "BORR_FST_NM");
                String lastName = requireNonBlank(str(row, "BORR_LST_NM"), "BORR_LST_NM");

                Optional<Borrower> existing = borrowerRepository.findByExternalId(legacyPk);
                Borrower entity = existing.orElseGet(Borrower::new);
                entity.setExternalId(legacyPk.trim());
                entity.setFirstName(firstName);
                entity.setLastName(lastName);
                entity.setMiddleInitial(trimToNull(str(row, "BORR_MID_INIT")));
                entity.setSsnHash(trimToNull(str(row, "BORR_SSN_ENCR")));
                entity.setDateOfBirth(LegacyValueParser.parseDateStrict(str(row, "BORR_DOB_DT"), "BORR_DOB_DT", false));
                entity.setAddressLine1(trimToNull(str(row, "BORR_ADDR_LN1")));
                entity.setAddressLine2(trimToNull(str(row, "BORR_ADDR_LN2")));
                entity.setCity(trimToNull(str(row, "BORR_CTY_NM")));
                entity.setState(trimToNull(str(row, "BORR_ST_CD")));
                entity.setZipCode(trimToNull(str(row, "BORR_ZIP_CD")));
                entity.setPhone(trimToNull(str(row, "BORR_PH_NBR")));
                entity.setEmail(trimToNull(str(row, "BORR_EMAIL_ADDR")));
                entity.setCreditScore(LegacyValueParser.parseIntegerStrict(str(row, "BORR_CRDT_SCR"), "BORR_CRDT_SCR", false));
                entity.setEmploymentStatus(trimToNull(str(row, "BORR_EMP_STAT")));
                entity.setAnnualIncome(LegacyValueParser.parseAmountStrict(str(row, "BORR_ANN_INCM"), "BORR_ANN_INCM", false));
                entity.setStatus(LegacyValueParser.expandBorrowerStatusStrict(str(row, "BORR_STAT_CD"), "BORR_STAT_CD"));
                entity.setCreatedAt(cretDt != null ? cretDt.atStartOfDay() : entity.getCreatedAt());
                entity.setUpdatedAt(updtDt != null ? updtDt.atStartOfDay() : entity.getUpdatedAt());

                borrowerRepository.saveAndFlush(entity);
                if (existing.isPresent()) {
                    updated++;
                } else {
                    inserted++;
                }
                maxWatermark = maxDate(maxWatermark, rowWatermark);
            } catch (LegacyParseException ex) {
                recordReject(TABLE_BORROWERS, legacyPk, ex.getColumnName(), ex.getMessage(), ex.getRawValue());
                rejected++;
            } catch (Exception ex) {
                recordReject(TABLE_BORROWERS, legacyPk, null, ex.getMessage(), null);
                rejected++;
            }
        }

        updateEtlState(TABLE_BORROWERS, maxWatermark, inserted, updated, rejected);
        return new TableStats(inserted, updated, rejected, skipped);
    }

    private TableStats migrateLoanProducts() {
        int inserted = 0;
        int updated = 0;
        int rejected = 0;
        int skipped = 0;
        LocalDate maxWatermark = getLastWatermark(TABLE_PRODUCTS);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM CDW_LN_PROD");
        for (Map<String, Object> row : rows) {
            String legacyPk = str(row, "PROD_CD");
            try {
                if (isBlank(legacyPk)) {
                    throw new LegacyParseException("PROD_CD", legacyPk, "Primary key PROD_CD is blank");
                }
                String name = requireNonBlank(str(row, "PROD_DESC_TXT"), "PROD_DESC_TXT");
                String type = requireNonBlank(str(row, "PROD_TYP_CD"), "PROD_TYP_CD");
                Integer termMonths = LegacyValueParser.parseIntegerStrict(str(row, "PROD_TERM_MOS"), "PROD_TERM_MOS", true);
                String rateType = requireNonBlank(str(row, "PROD_RT_TYP"), "PROD_RT_TYP");
                var minAmount = LegacyValueParser.parseAmountStrict(str(row, "PROD_MIN_AMT"), "PROD_MIN_AMT", false);
                var maxAmount = LegacyValueParser.parseAmountStrict(str(row, "PROD_MAX_AMT"), "PROD_MAX_AMT", false);
                Boolean active = LegacyValueParser.parseProductActiveStrict(str(row, "PROD_STAT_CD"), "PROD_STAT_CD");
                LocalDate effectiveDate = LegacyValueParser.parseDateStrict(str(row, "PROD_EFF_DT"), "PROD_EFF_DT", false);
                LocalDate expirationDate = LegacyValueParser.parseDateStrict(str(row, "PROD_EXP_DT"), "PROD_EXP_DT", false);

                Optional<LoanProduct> existing = loanProductRepository.findByProductCode(legacyPk.trim());
                if (existing.isPresent()) {
                    LoanProduct cur = existing.get();
                    boolean unchanged = Objects.equals(cur.getName(), name)
                            && Objects.equals(cur.getType(), type)
                            && Objects.equals(cur.getTermMonths(), termMonths)
                            && Objects.equals(cur.getRateType(), rateType)
                            && Objects.equals(cur.getMinAmount(), minAmount)
                            && Objects.equals(cur.getMaxAmount(), maxAmount)
                            && Objects.equals(cur.getActive(), active)
                            && Objects.equals(cur.getEffectiveDate(), effectiveDate)
                            && Objects.equals(cur.getExpirationDate(), expirationDate);
                    if (unchanged) {
                        skipped++;
                        continue;
                    }
                }

                LoanProduct entity = existing.orElseGet(LoanProduct::new);
                entity.setProductCode(legacyPk.trim());
                entity.setName(name);
                entity.setType(type);
                entity.setTermMonths(termMonths);
                entity.setRateType(rateType);
                entity.setMinAmount(minAmount);
                entity.setMaxAmount(maxAmount);
                entity.setActive(active);
                entity.setEffectiveDate(effectiveDate);
                entity.setExpirationDate(expirationDate);

                loanProductRepository.saveAndFlush(entity);
                if (existing.isPresent()) {
                    updated++;
                } else {
                    inserted++;
                }
                maxWatermark = maxDate(maxWatermark, effectiveDate);
            } catch (LegacyParseException ex) {
                recordReject(TABLE_PRODUCTS, legacyPk, ex.getColumnName(), ex.getMessage(), ex.getRawValue());
                rejected++;
            } catch (Exception ex) {
                recordReject(TABLE_PRODUCTS, legacyPk, null, ex.getMessage(), null);
                rejected++;
            }
        }

        updateEtlState(TABLE_PRODUCTS, maxWatermark, inserted, updated, rejected);
        return new TableStats(inserted, updated, rejected, skipped);
    }

    private TableStats migrateLoanAccounts() {
        LocalDate lastWatermark = getLastWatermark(TABLE_LOANS);
        LocalDate maxWatermark = lastWatermark;
        int inserted = 0;
        int updated = 0;
        int rejected = 0;
        int skipped = 0;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM CDW_LN_ACCT");
        for (Map<String, Object> row : rows) {
            String legacyPk = str(row, "LN_ACCT_NBR");
            try {
                if (isBlank(legacyPk)) {
                    throw new LegacyParseException("LN_ACCT_NBR", legacyPk, "Primary key LN_ACCT_NBR is blank");
                }
                LocalDate cretDt = LegacyValueParser.parseDateStrict(str(row, "LN_CRET_DT"), "LN_CRET_DT", false);
                LocalDate updtDt = LegacyValueParser.parseDateStrict(str(row, "LN_UPDT_DT"), "LN_UPDT_DT", false);
                LocalDate rowWatermark = maxDate(cretDt, updtDt);

                if (lastWatermark != null && rowWatermark != null && !rowWatermark.isAfter(lastWatermark)) {
                    skipped++;
                    continue;
                }

                String borrId = requireNonBlank(str(row, "BORR_ID"), "BORR_ID");
                Borrower borrower = borrowerRepository.findByExternalId(borrId)
                        .orElseThrow(() -> new LegacyParseException("BORR_ID", borrId, "Orphan borrower FK: " + borrId));

                String prodCd = requireNonBlank(str(row, "PROD_CD"), "PROD_CD");
                LoanProduct product = loanProductRepository.findByProductCode(prodCd)
                        .orElseThrow(() -> new LegacyParseException("PROD_CD", prodCd, "Orphan product FK: " + prodCd));

                Optional<LoanAccount> existing = loanAccountRepository.findByAccountNumber(legacyPk.trim());
                LoanAccount entity = existing.orElseGet(LoanAccount::new);
                entity.setAccountNumber(legacyPk.trim());
                entity.setBorrower(borrower);
                entity.setProduct(product);
                entity.setOriginalAmount(LegacyValueParser.parseAmountStrict(str(row, "LN_ORIG_AMT"), "LN_ORIG_AMT", true));
                entity.setCurrentBalance(LegacyValueParser.parseAmountStrict(str(row, "LN_CURR_BAL"), "LN_CURR_BAL", true));
                entity.setInterestRate(LegacyValueParser.parseDecimalStrict(str(row, "LN_INT_RT"), "LN_INT_RT", true));
                entity.setTermMonths(LegacyValueParser.parseIntegerStrict(str(row, "LN_TERM_MOS"), "LN_TERM_MOS", true));
                entity.setMonthlyPayment(LegacyValueParser.parseAmountStrict(str(row, "LN_PMT_AMT"), "LN_PMT_AMT", true));
                entity.setOriginationDate(LegacyValueParser.parseDateStrict(str(row, "LN_ORIG_DT"), "LN_ORIG_DT", true));
                entity.setMaturityDate(LegacyValueParser.parseDateStrict(str(row, "LN_MAT_DT"), "LN_MAT_DT", true));
                entity.setFirstPaymentDate(LegacyValueParser.parseDateStrict(str(row, "LN_1ST_PMT_DT"), "LN_1ST_PMT_DT", false));
                entity.setNextPaymentDate(LegacyValueParser.parseDateStrict(str(row, "LN_NXT_PMT_DT"), "LN_NXT_PMT_DT", false));
                entity.setStatus(LegacyValueParser.expandLoanStatusStrict(str(row, "LN_STAT_CD"), "LN_STAT_CD"));
                entity.setDelinquencyDays(LegacyValueParser.parseIntegerStrict(str(row, "LN_DLQ_DAYS"), "LN_DLQ_DAYS", false));
                entity.setEscrowBalance(LegacyValueParser.parseAmountStrict(str(row, "LN_ESCROW_BAL"), "LN_ESCROW_BAL", false));
                entity.setLtvPercent(LegacyValueParser.parseDecimalStrict(str(row, "LN_LTV_PCT"), "LN_LTV_PCT", false));

                PropertyInfo prop = entity.getProperty() != null ? entity.getProperty() : new PropertyInfo();
                prop.setAddress(trimToNull(str(row, "PROP_ADDR_LN1")));
                prop.setCity(trimToNull(str(row, "PROP_CTY_NM")));
                prop.setState(trimToNull(str(row, "PROP_ST_CD")));
                prop.setZip(trimToNull(str(row, "PROP_ZIP_CD")));
                prop.setType(LegacyValueParser.expandPropertyTypeStrict(str(row, "PROP_TYP_CD")));
                prop.setAppraisedValue(LegacyValueParser.parseAmountStrict(str(row, "PROP_APRS_VAL"), "PROP_APRS_VAL", false));
                entity.setProperty(prop);

                entity.setCreatedAt(cretDt != null ? cretDt.atStartOfDay() : entity.getCreatedAt());
                entity.setUpdatedAt(updtDt != null ? updtDt.atStartOfDay() : entity.getUpdatedAt());

                loanAccountRepository.saveAndFlush(entity);
                if (existing.isPresent()) {
                    updated++;
                } else {
                    inserted++;
                }
                maxWatermark = maxDate(maxWatermark, rowWatermark);
            } catch (LegacyParseException ex) {
                recordReject(TABLE_LOANS, legacyPk, ex.getColumnName(), ex.getMessage(), ex.getRawValue());
                rejected++;
            } catch (Exception ex) {
                recordReject(TABLE_LOANS, legacyPk, null, ex.getMessage(), null);
                rejected++;
            }
        }

        updateEtlState(TABLE_LOANS, maxWatermark, inserted, updated, rejected);
        return new TableStats(inserted, updated, rejected, skipped);
    }

    private TableStats migratePayments() {
        LocalDate lastWatermark = getLastWatermark(TABLE_PAYMENTS);
        LocalDate maxWatermark = lastWatermark;
        int inserted = 0;
        int updated = 0;
        int rejected = 0;
        int skipped = 0;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM CDW_PMT_HIST");
        for (Map<String, Object> row : rows) {
            String legacyPk = str(row, "PMT_SEQ_NBR");
            try {
                if (isBlank(legacyPk)) {
                    throw new LegacyParseException("PMT_SEQ_NBR", legacyPk, "Primary key PMT_SEQ_NBR is blank");
                }
                LocalDate cretDt = LegacyValueParser.parseDateStrict(str(row, "PMT_CRET_DT"), "PMT_CRET_DT", false);
                LocalDate updtDt = LegacyValueParser.parseDateStrict(str(row, "PMT_UPDT_DT"), "PMT_UPDT_DT", false);
                LocalDate rowWatermark = maxDate(cretDt, updtDt);

                if (lastWatermark != null && rowWatermark != null && !rowWatermark.isAfter(lastWatermark)) {
                    skipped++;
                    continue;
                }

                String loanAcctNbr = requireNonBlank(str(row, "LN_ACCT_NBR"), "LN_ACCT_NBR");
                LoanAccount loanAccount = loanAccountRepository.findByAccountNumber(loanAcctNbr)
                        .orElseThrow(() -> new LegacyParseException("LN_ACCT_NBR", loanAcctNbr, "Orphan loan account FK: " + loanAcctNbr));

                Optional<Payment> existing = paymentRepository.findByExternalId(legacyPk.trim());
                Payment entity = existing.orElseGet(Payment::new);
                entity.setExternalId(legacyPk.trim());
                entity.setLoanAccount(loanAccount);
                entity.setPaymentDate(LegacyValueParser.parseDateStrict(str(row, "PMT_DT"), "PMT_DT", true));
                entity.setTotalAmount(LegacyValueParser.parseAmountStrict(str(row, "PMT_AMT"), "PMT_AMT", true));
                entity.setPrincipalAmount(LegacyValueParser.parseAmountStrict(str(row, "PMT_PRIN_AMT"), "PMT_PRIN_AMT", false));
                entity.setInterestAmount(LegacyValueParser.parseAmountStrict(str(row, "PMT_INT_AMT"), "PMT_INT_AMT", false));
                entity.setEscrowAmount(LegacyValueParser.parseAmountStrict(str(row, "PMT_ESCROW_AMT"), "PMT_ESCROW_AMT", false));
                entity.setLateFee(LegacyValueParser.parseAmountStrict(str(row, "PMT_LATE_FEE"), "PMT_LATE_FEE", false));
                entity.setType(LegacyValueParser.expandPaymentTypeStrict(str(row, "PMT_TYP_CD"), "PMT_TYP_CD"));
                entity.setStatus(LegacyValueParser.expandPaymentStatusStrict(str(row, "PMT_STAT_CD"), "PMT_STAT_CD"));
                entity.setReceivedDate(LegacyValueParser.parseDateStrict(str(row, "PMT_RECV_DT"), "PMT_RECV_DT", false));
                entity.setProcessedDate(LegacyValueParser.parseDateStrict(str(row, "PMT_PROC_DT"), "PMT_PROC_DT", false));
                entity.setCreatedAt(cretDt != null ? cretDt.atStartOfDay() : entity.getCreatedAt());
                entity.setUpdatedAt(updtDt != null ? updtDt.atStartOfDay() : entity.getUpdatedAt());

                paymentRepository.saveAndFlush(entity);
                if (existing.isPresent()) {
                    updated++;
                } else {
                    inserted++;
                }
                maxWatermark = maxDate(maxWatermark, rowWatermark);
            } catch (LegacyParseException ex) {
                recordReject(TABLE_PAYMENTS, legacyPk, ex.getColumnName(), ex.getMessage(), ex.getRawValue());
                rejected++;
            } catch (Exception ex) {
                recordReject(TABLE_PAYMENTS, legacyPk, null, ex.getMessage(), null);
                rejected++;
            }
        }

        updateEtlState(TABLE_PAYMENTS, maxWatermark, inserted, updated, rejected);
        return new TableStats(inserted, updated, rejected, skipped);
    }

    private LocalDate getLastWatermark(String sourceTable) {
        List<Date> results = jdbcTemplate.query(
                "SELECT last_watermark FROM etl_state WHERE source_table = ?",
                (rs, rowNum) -> rs.getDate("last_watermark"),
                sourceTable);
        if (results.isEmpty() || results.get(0) == null) {
            return null;
        }
        return results.get(0).toLocalDate();
    }

    private void updateEtlState(String sourceTable, LocalDate watermark, int inserted, int updated, int rejected) {
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM etl_state WHERE source_table = ?", Integer.class, sourceTable);
        Date sqlDate = watermark != null ? Date.valueOf(watermark) : null;
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        if (exists != null && exists > 0) {
            jdbcTemplate.update(
                    "UPDATE etl_state SET last_watermark = ?, last_run_at = ?, rows_inserted = ?, rows_updated = ?, rows_rejected = ? WHERE source_table = ?",
                    sqlDate, now, inserted, updated, rejected, sourceTable);
        } else {
            jdbcTemplate.update(
                    "INSERT INTO etl_state (source_table, last_watermark, last_run_at, rows_inserted, rows_updated, rows_rejected) VALUES (?, ?, ?, ?, ?, ?)",
                    sourceTable, sqlDate, now, inserted, updated, rejected);
        }
    }

    private void recordReject(String sourceTable, String legacyPk, String columnName, String reason, String rawValue) {
        log.warn("ETL reject [{} pk={} col={}]: {} (raw={})", sourceTable, legacyPk, columnName, reason, rawValue);
        jdbcTemplate.update(
                "INSERT INTO etl_rejects (source_table, legacy_pk, column_name, reason, raw_value) VALUES (?, ?, ?, ?, ?)",
                sourceTable,
                legacyPk,
                columnName,
                truncate(reason, 500),
                truncate(rawValue, 500));
    }

    private int countQuery(String sql) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count != null ? count : 0;
    }

    private static boolean isParseable(Runnable parser) {
        try {
            parser.run();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private static String str(Map<String, Object> row, String key) {
        Object val = row.get(key);
        return val != null ? val.toString() : null;
    }

    private static boolean isBlank(String val) {
        return val == null || val.isBlank();
    }

    private static String trimToNull(String val) {
        return isBlank(val) ? null : val.trim();
    }

    private static String requireNonBlank(String val, String column) {
        if (isBlank(val)) {
            throw new LegacyParseException(column, val, "Required column " + column + " is blank");
        }
        return val.trim();
    }

    private static LocalDate maxDate(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static String truncate(String val, int maxLen) {
        if (val == null || val.length() <= maxLen) return val;
        return val.substring(0, maxLen);
    }

    public record ProfileReport(int blankRequiredRows, int unparseableRows, int duplicateKeys, int orphanForeignKeys) {
    }

    public record TableStats(int inserted, int updated, int rejected, int skipped) {
    }

    public record MigrationReport(ProfileReport profile, Map<String, TableStats> tables) {
    }
}
