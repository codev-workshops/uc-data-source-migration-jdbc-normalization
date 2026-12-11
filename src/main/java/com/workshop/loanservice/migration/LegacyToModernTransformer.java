package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanProduct;
import com.workshop.loanservice.entity.modern.Payment;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import static com.workshop.loanservice.migration.LegacyValueParser.isBlank;

/** Applies the column mappings in data/mappings/column_mappings.md to single legacy rows. */
@Component
public class LegacyToModernTransformer {

    private final SsnHasher ssnHasher;

    public LegacyToModernTransformer(SsnHasher ssnHasher) {
        this.ssnHasher = ssnHasher;
    }

    public Transformed<Borrower> toBorrower(LegacyBorrower src, LocalDateTime migratedAt) {
        RowReader r = new RowReader();
        List<FieldIssue> warnings = new ArrayList<>();
        Borrower b = new Borrower();
        b.setExternalId(r.key("BORR_ID", src.getBorrowerId()));
        b.setFirstName(r.text("BORR_FST_NM", src.getFirstName(), true));
        b.setLastName(r.text("BORR_LST_NM", src.getLastName(), true));
        b.setMiddleInitial(r.text("BORR_MID_INIT", src.getMiddleInitial(), false));
        b.setSsnHash(r.read("BORR_SSN_ENCR", src.getSsnEncrypted(), false, ssnHasher::hash));
        b.setDateOfBirth(r.read("BORR_DOB_DT", src.getDateOfBirth(), false, LegacyValueParser::parseDate));
        b.setAddressLine1(r.text("BORR_ADDR_LN1", src.getAddressLine1(), false));
        b.setAddressLine2(r.text("BORR_ADDR_LN2", src.getAddressLine2(), false));
        b.setCity(r.text("BORR_CTY_NM", src.getCity(), false));
        b.setState(r.text("BORR_ST_CD", src.getStateCode(), false));
        b.setZipCode(r.text("BORR_ZIP_CD", src.getZipCode(), false));
        b.setPhone(r.text("BORR_PH_NBR", src.getPhoneNumber(), false));
        b.setEmail(r.text("BORR_EMAIL_ADDR", src.getEmail(), false));
        b.setCreditScore(r.read("BORR_CRDT_SCR", src.getCreditScore(), false, LegacyValueParser::parseInteger));
        b.setEmploymentStatus(r.text("BORR_EMP_STAT", src.getEmploymentStatus(), false));
        b.setAnnualIncome(r.read("BORR_ANN_INCM", src.getAnnualIncome(), false, v -> LegacyValueParser.parseAmount(v, 12, 2)));
        b.setStatus(r.read("BORR_STAT_CD", src.getStatusCode(), false, LegacyValueParser::borrowerStatus));
        b.setCreatedAt(timestamp(r, warnings, "BORR_CRET_DT", src.getCreatedDate(), migratedAt));
        b.setUpdatedAt(timestamp(r, warnings, "BORR_UPDT_DT", src.getUpdatedDate(), migratedAt));
        return new Transformed<>(b, r.errors(), warnings);
    }

    public Transformed<LoanProduct> toLoanProduct(LegacyLoanProduct src) {
        RowReader r = new RowReader();
        LoanProduct p = new LoanProduct();
        p.setCode(r.key("PROD_CD", src.getProductCode()));
        p.setName(r.text("PROD_DESC_TXT", src.getDescription(), true));
        p.setType(r.read("PROD_TYP_CD", src.getTypeCode(), true, LegacyValueParser::productType));
        p.setTermMonths(r.read("PROD_TERM_MOS", src.getTermMonths(), true, LegacyValueParser::parseInteger));
        p.setRateType(r.read("PROD_RT_TYP", src.getRateType(), true, LegacyValueParser::rateType));
        p.setMinAmount(r.read("PROD_MIN_AMT", src.getMinAmount(), false, v -> LegacyValueParser.parseAmount(v, 12, 2)));
        p.setMaxAmount(r.read("PROD_MAX_AMT", src.getMaxAmount(), false, v -> LegacyValueParser.parseAmount(v, 12, 2)));
        p.setActive(r.read("PROD_STAT_CD", src.getStatusCode(), false, LegacyValueParser::productActive));
        p.setEffectiveDate(r.read("PROD_EFF_DT", src.getEffectiveDate(), false, LegacyValueParser::parseDate));
        p.setExpirationDate(r.read("PROD_EXP_DT", src.getExpirationDate(), false, LegacyValueParser::parseDate));
        return new Transformed<>(p, r.errors(), List.of());
    }

    /**
     * @param borrowers resolves a trimmed BORR_ID to the migrated borrower (null when missing/quarantined)
     * @param products  resolves a trimmed PROD_CD to the migrated product (null when missing/quarantined)
     */
    public Transformed<LoanAccount> toLoanAccount(LegacyLoanAccount src, Function<String, Borrower> borrowers,
                                                  Function<String, LoanProduct> products, LocalDateTime migratedAt) {
        RowReader r = new RowReader();
        List<FieldIssue> warnings = new ArrayList<>();
        LoanAccount a = new LoanAccount();
        a.setAccountNumber(r.key("LN_ACCT_NBR", src.getLoanAccountNumber()));

        String borrowerId = r.key("BORR_ID", src.getBorrowerId());
        if (borrowerId != null) {
            Borrower borrower = borrowers.apply(borrowerId);
            if (borrower == null) {
                r.error("BORR_ID", src.getBorrowerId(),
                        "no migrated borrower with this BORR_ID (missing from CDW_BORR_MSTR or quarantined)");
            } else {
                a.setBorrower(borrower);
                warnIfDifferent(warnings, "BORR_FST_NM", src.getBorrowerFirstName(), borrower.getFirstName());
                warnIfDifferent(warnings, "BORR_LST_NM", src.getBorrowerLastName(), borrower.getLastName());
            }
        }
        String productCode = r.key("PROD_CD", src.getProductCode());
        if (productCode != null) {
            LoanProduct product = products.apply(productCode);
            if (product == null) {
                r.error("PROD_CD", src.getProductCode(),
                        "no migrated product with this PROD_CD (missing from CDW_LN_PROD or quarantined)");
            } else {
                a.setProduct(product);
            }
        }

        a.setOriginalAmount(r.read("LN_ORIG_AMT", src.getOriginalAmount(), true, v -> LegacyValueParser.parseAmount(v, 12, 2)));
        a.setCurrentBalance(r.read("LN_CURR_BAL", src.getCurrentBalance(), true, v -> LegacyValueParser.parseAmount(v, 12, 2)));
        a.setInterestRate(r.read("LN_INT_RT", src.getInterestRate(), true, v -> LegacyValueParser.parseDecimal(v, 5, 3)));
        a.setTermMonths(r.read("LN_TERM_MOS", src.getTermMonths(), true, LegacyValueParser::parseInteger));
        a.setMonthlyPayment(r.read("LN_PMT_AMT", src.getMonthlyPayment(), true, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        a.setOriginationDate(r.read("LN_ORIG_DT", src.getOriginationDate(), true, LegacyValueParser::parseDate));
        a.setMaturityDate(r.read("LN_MAT_DT", src.getMaturityDate(), true, LegacyValueParser::parseDate));
        a.setFirstPaymentDate(r.read("LN_1ST_PMT_DT", src.getFirstPaymentDate(), false, LegacyValueParser::parseDate));
        a.setNextPaymentDate(r.read("LN_NXT_PMT_DT", src.getNextPaymentDate(), false, LegacyValueParser::parseDate));
        a.setStatus(r.read("LN_STAT_CD", src.getStatusCode(), false, LegacyValueParser::loanStatus));
        a.setDelinquencyDays(r.read("LN_DLQ_DAYS", src.getDelinquencyDays(), false, LegacyValueParser::parseInteger));
        a.setEscrowBalance(r.read("LN_ESCROW_BAL", src.getEscrowBalance(), false, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        a.setLtvPercent(r.read("LN_LTV_PCT", src.getLtvPercent(), false, v -> LegacyValueParser.parseDecimal(v, 5, 2)));
        a.setPropertyAddress(r.text("PROP_ADDR_LN1", src.getPropertyAddress(), false));
        a.setPropertyCity(r.text("PROP_CTY_NM", src.getPropertyCity(), false));
        a.setPropertyState(r.text("PROP_ST_CD", src.getPropertyState(), false));
        a.setPropertyZip(r.text("PROP_ZIP_CD", src.getPropertyZip(), false));
        a.setPropertyType(r.read("PROP_TYP_CD", src.getPropertyType(), false, LegacyValueParser::propertyType));
        a.setAppraisedValue(r.read("PROP_APRS_VAL", src.getAppraisedValue(), false, v -> LegacyValueParser.parseAmount(v, 12, 2)));
        a.setCreatedAt(timestamp(r, warnings, "LN_CRET_DT", src.getCreatedDate(), migratedAt));
        a.setUpdatedAt(timestamp(r, warnings, "LN_UPDT_DT", src.getUpdatedDate(), migratedAt));
        return new Transformed<>(a, r.errors(), warnings);
    }

    /** @param loanAccounts resolves a trimmed LN_ACCT_NBR to the migrated account (null when missing/quarantined) */
    public Transformed<Payment> toPayment(LegacyPayment src, Function<String, LoanAccount> loanAccounts,
                                          LocalDateTime migratedAt) {
        RowReader r = new RowReader();
        List<FieldIssue> warnings = new ArrayList<>();
        Payment p = new Payment();
        p.setExternalRef(r.key("PMT_SEQ_NBR", src.getPaymentSequenceNumber()));
        String accountNumber = r.key("LN_ACCT_NBR", src.getLoanAccountNumber());
        if (accountNumber != null) {
            LoanAccount account = loanAccounts.apply(accountNumber);
            if (account == null) {
                r.error("LN_ACCT_NBR", src.getLoanAccountNumber(),
                        "no migrated loan account with this LN_ACCT_NBR (missing from CDW_LN_ACCT or quarantined)");
            } else {
                p.setLoanAccount(account);
            }
        }
        p.setPaymentDate(r.read("PMT_DT", src.getPaymentDate(), true, LegacyValueParser::parseDate));
        p.setTotalAmount(r.read("PMT_AMT", src.getTotalAmount(), true, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        p.setPrincipalAmount(r.read("PMT_PRIN_AMT", src.getPrincipalAmount(), false, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        p.setInterestAmount(r.read("PMT_INT_AMT", src.getInterestAmount(), false, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        p.setEscrowAmount(r.read("PMT_ESCROW_AMT", src.getEscrowAmount(), false, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        p.setLateFee(r.read("PMT_LATE_FEE", src.getLateFee(), false, v -> LegacyValueParser.parseAmount(v, 10, 2)));
        p.setType(r.read("PMT_TYP_CD", src.getTypeCode(), true, LegacyValueParser::paymentType));
        p.setStatus(r.read("PMT_STAT_CD", src.getStatusCode(), true, LegacyValueParser::paymentStatus));
        p.setReceivedDate(r.read("PMT_RECV_DT", src.getReceivedDate(), false, LegacyValueParser::parseDate));
        p.setProcessedDate(r.read("PMT_PROC_DT", src.getProcessedDate(), false, LegacyValueParser::parseDate));
        p.setCreatedAt(timestamp(r, warnings, "PMT_CRET_DT", src.getCreatedDate(), migratedAt));
        p.setUpdatedAt(timestamp(r, warnings, "PMT_UPDT_DT", src.getUpdatedDate(), migratedAt));
        return new Transformed<>(p, r.errors(), warnings);
    }

    private static LocalDateTime timestamp(RowReader r, List<FieldIssue> warnings, String field, String raw,
                                           LocalDateTime fallback) {
        LocalDate date = r.read(field, raw, false, LegacyValueParser::parseDate);
        if (date != null) {
            return date.atStartOfDay();
        }
        if (isBlank(raw)) {
            warnings.add(new FieldIssue(field, raw, "blank audit date; defaulted to migration time"));
        }
        return fallback;
    }

    private static void warnIfDifferent(List<FieldIssue> warnings, String field, String denormalized, String master) {
        if (!Objects.equals(denormalized, master)) {
            warnings.add(new FieldIssue(field, denormalized,
                    "denormalized value differs from CDW_BORR_MSTR ('" + master + "'); modern uses the borrower FK"));
        }
    }
}
