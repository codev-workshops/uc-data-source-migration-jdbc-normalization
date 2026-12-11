package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.BorrowerStatus;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanProduct;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;
import com.workshop.loanservice.entity.modern.PropertyType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyToModernTransformerTest {

    private static final LocalDateTime MIGRATED_AT = LocalDateTime.of(2026, 1, 1, 9, 0);

    private final LegacyToModernTransformer transformer = new LegacyToModernTransformer(LegacyFixtures.hasher());

    private final Borrower borrower = transformer.toBorrower(LegacyFixtures.borrower("B-10001"), MIGRATED_AT).entity();
    private final LoanProduct product = transformer.toLoanProduct(LegacyFixtures.product("FXD30")).entity();

    @Test
    void transformsBorrower() {
        Transformed<Borrower> result = transformer.toBorrower(LegacyFixtures.borrower(" B-10001 "), MIGRATED_AT);

        assertThat(result.ok()).isTrue();
        assertThat(result.warnings()).isEmpty();
        Borrower b = result.entity();
        assertThat(b.getExternalId()).isEqualTo("B-10001");
        assertThat(b.getDateOfBirth()).isEqualTo(LocalDate.of(1985, 3, 12));
        assertThat(b.getAnnualIncome()).isEqualByComparingTo("125000.00");
        assertThat(b.getCreditScore()).isEqualTo(742);
        assertThat(b.getStatus()).isEqualTo(BorrowerStatus.ACTIVE);
        assertThat(b.getSsnHash()).startsWith(SsnHasher.PREFIX).doesNotContain("ENC_XXX_001");
        assertThat(b.getCreatedAt()).isEqualTo(LocalDate.of(2019, 1, 10).atStartOfDay());
        assertThat(b.getMiddleInitial()).isEqualTo("R");
    }

    @Test
    void borrowerOptionalBlanksBecomeNullAndBlankAuditDatesDefaultToMigrationTime() {
        LegacyBorrower src = LegacyFixtures.borrower("B-1");
        src.setMiddleInitial(" ");
        src.setSsnEncrypted(null);
        src.setAnnualIncome("");
        src.setStatusCode(null);
        src.setCreatedDate("");
        src.setUpdatedDate(null);

        Transformed<Borrower> result = transformer.toBorrower(src, MIGRATED_AT);

        assertThat(result.ok()).isTrue();
        assertThat(result.entity().getMiddleInitial()).isNull();
        assertThat(result.entity().getSsnHash()).isNull();
        assertThat(result.entity().getAnnualIncome()).isNull();
        assertThat(result.entity().getStatus()).isNull();
        assertThat(result.entity().getCreatedAt()).isEqualTo(MIGRATED_AT);
        assertThat(result.entity().getUpdatedAt()).isEqualTo(MIGRATED_AT);
        assertThat(result.warnings()).extracting(FieldIssue::field).containsExactly("BORR_CRET_DT", "BORR_UPDT_DT");
    }

    @Test
    void collectsEveryMalformedBorrowerField() {
        LegacyBorrower src = LegacyFixtures.borrower(" ");
        src.setFirstName(null);
        src.setDateOfBirth("1985-03-12");
        src.setCreditScore("7x0");
        src.setAnnualIncome("12,34");
        src.setStatusCode("XXX");
        src.setCreatedDate("31/12/2019");

        Transformed<Borrower> result = transformer.toBorrower(src, MIGRATED_AT);

        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).extracting(FieldIssue::field).containsExactly("BORR_ID", "BORR_FST_NM",
                "BORR_DOB_DT", "BORR_CRDT_SCR", "BORR_ANN_INCM", "BORR_STAT_CD", "BORR_CRET_DT");
        assertThat(result.errors()).extracting(FieldIssue::rawValue).contains("1985-03-12", "7x0", "12,34");
    }

    @Test
    void transformsProduct() {
        LegacyLoanProduct src = LegacyFixtures.product("ARM51");
        src.setTypeCode("ARM");
        src.setRateType("VARIABLE");
        src.setStatusCode("INA");
        src.setExpirationDate("12/31/2030");

        Transformed<LoanProduct> result = transformer.toLoanProduct(src);

        assertThat(result.ok()).isTrue();
        LoanProduct p = result.entity();
        assertThat(p.getCode()).isEqualTo("ARM51");
        assertThat(p.getType()).isEqualTo("ARM");
        assertThat(p.getRateType()).isEqualTo("VARIABLE");
        assertThat(p.getActive()).isFalse();
        assertThat(p.getTermMonths()).isEqualTo(360);
        assertThat(p.getMinAmount()).isEqualByComparingTo("50000");
        assertThat(p.getMaxAmount()).isEqualByComparingTo("766550");
        assertThat(p.getEffectiveDate()).isEqualTo(LocalDate.of(2015, 1, 1));
        assertThat(p.getExpirationDate()).isEqualTo(LocalDate.of(2030, 12, 31));
    }

    @Test
    void quarantinesProductWithMissingOrInvalidRequiredFields() {
        LegacyLoanProduct src = LegacyFixtures.product("BAD");
        src.setDescription("  ");
        src.setTypeCode("BALLOON");
        src.setTermMonths("thirty");

        assertThat(transformer.toLoanProduct(src).errors()).extracting(FieldIssue::field)
                .containsExactly("PROD_DESC_TXT", "PROD_TYP_CD", "PROD_TERM_MOS");
    }

    @Test
    void transformsLoanAccountAndResolvesForeignKeys() {
        LegacyLoanAccount src = LegacyFixtures.account("LN-2019-00142", " B-10001", "FXD30 ");
        src.setStatusCode("FRB");
        src.setPropertyType("CND");

        Transformed<LoanAccount> result = transformer.toLoanAccount(src, Map.of("B-10001", borrower)::get,
                Map.of("FXD30", product)::get, MIGRATED_AT);

        assertThat(result.ok()).isTrue();
        assertThat(result.warnings()).isEmpty();
        LoanAccount a = result.entity();
        assertThat(a.getBorrower()).isSameAs(borrower);
        assertThat(a.getProduct()).isSameAs(product);
        assertThat(a.getOriginalAmount()).isEqualByComparingTo("285000");
        assertThat(a.getCurrentBalance()).isEqualTo(new BigDecimal("271432.56"));
        assertThat(a.getInterestRate()).isEqualTo(new BigDecimal("4.750"));
        assertThat(a.getMonthlyPayment()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(a.getOriginationDate()).isEqualTo(LocalDate.of(2019, 2, 15));
        assertThat(a.getMaturityDate()).isEqualTo(LocalDate.of(2049, 3, 1));
        assertThat(a.getStatus()).isEqualTo(LoanStatus.FORBEARANCE);
        assertThat(a.getPropertyType()).isEqualTo(PropertyType.CONDOMINIUM);
        assertThat(a.getLtvPercent()).isEqualTo(new BigDecimal("78.50"));
        assertThat(a.getDelinquencyDays()).isZero();
    }

    @Test
    void quarantinesLoanAccountWithUnknownBorrowerAndProduct() {
        Transformed<LoanAccount> result = transformer.toLoanAccount(
                LegacyFixtures.account("LN-1", "B-99999", "NOPE"), key -> null, key -> null, MIGRATED_AT);

        assertThat(result.ok()).isFalse();
        assertThat(result.errors()).extracting(FieldIssue::field).containsExactly("BORR_ID", "PROD_CD");
        assertThat(result.errors().get(0).message()).contains("no migrated borrower");
    }

    @Test
    void warnsWhenDenormalizedBorrowerNameDiffers() {
        LegacyLoanAccount src = LegacyFixtures.account("LN-1", "B-10001", "FXD30");
        src.setBorrowerLastName("Mitchel");

        Transformed<LoanAccount> result = transformer.toLoanAccount(src, Map.of("B-10001", borrower)::get,
                Map.of("FXD30", product)::get, MIGRATED_AT);

        assertThat(result.ok()).isTrue();
        assertThat(result.warnings()).extracting(FieldIssue::field).containsExactly("BORR_LST_NM");
    }

    @Test
    void quarantinesLoanAccountWithMalformedOrMissingValues() {
        LegacyLoanAccount src = LegacyFixtures.account(null, null, null);
        src.setOriginalAmount("285.000,00");
        src.setInterestRate("4.7505");
        src.setOriginationDate(" ");
        src.setPropertyType("XXX");

        Transformed<LoanAccount> result = transformer.toLoanAccount(src, key -> borrower, key -> product, MIGRATED_AT);

        assertThat(result.errors()).extracting(FieldIssue::field).containsExactly("LN_ACCT_NBR", "BORR_ID", "PROD_CD",
                "LN_ORIG_AMT", "LN_INT_RT", "LN_ORIG_DT", "PROP_TYP_CD");
    }

    @Test
    void transformsPaymentAndPreservesSequenceNumber() {
        LoanAccount account = transformer.toLoanAccount(LegacyFixtures.account("LN-2019-00142", "B-10001", "FXD30"),
                key -> borrower, key -> product, MIGRATED_AT).entity();
        LegacyPayment src = LegacyFixtures.payment(" PMT-2025120001 ", "LN-2019-00142");
        src.setTypeCode("PRE");
        src.setStatusCode("NSF");
        src.setLateFee("47.50");

        Transformed<Payment> result = transformer.toPayment(src, Map.of("LN-2019-00142", account)::get, MIGRATED_AT);

        assertThat(result.ok()).isTrue();
        Payment p = result.entity();
        assertThat(p.getExternalRef()).isEqualTo("PMT-2025120001");
        assertThat(p.getLoanAccount()).isSameAs(account);
        assertThat(p.getPaymentDate()).isEqualTo(LocalDate.of(2025, 12, 15));
        assertThat(p.getTotalAmount()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(p.getInterestAmount()).isEqualTo(new BigDecimal("1074.69"));
        assertThat(p.getLateFee()).isEqualTo(new BigDecimal("47.50"));
        assertThat(p.getType()).isEqualTo(PaymentType.PREPAYMENT);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.NSF);
        assertThat(p.getProcessedDate()).isEqualTo(LocalDate.of(2025, 12, 16));
    }

    @Test
    void quarantinesPaymentWithUnknownAccountOrMalformedValues() {
        LegacyPayment src = LegacyFixtures.payment("PMT-1", "LN-404");
        src.setPaymentDate("2025-12-15");
        src.setTotalAmount("");
        src.setPrincipalAmount("abc");
        src.setTypeCode(null);
        src.setStatusCode("XXX");

        Transformed<Payment> result = transformer.toPayment(src, key -> null, MIGRATED_AT);

        assertThat(result.errors()).extracting(FieldIssue::field).containsExactly("LN_ACCT_NBR", "PMT_DT", "PMT_AMT",
                "PMT_PRIN_AMT", "PMT_TYP_CD", "PMT_STAT_CD");
        assertThat(result.errors().get(0).message()).contains("no migrated loan account");
    }
}
