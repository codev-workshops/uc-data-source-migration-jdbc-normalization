package com.workshop.loanservice.migration;

import com.workshop.loanservice.config.AppProperties;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;

/** Well-formed legacy rows in the CDW string formats; tests break individual fields. */
final class LegacyFixtures {

    static final String SSN_KEY = "unit-test-key";

    private LegacyFixtures() {
    }

    static SsnHasher hasher() {
        AppProperties properties = new AppProperties();
        properties.getMigration().setSsnHashKey(SSN_KEY);
        return new SsnHasher(properties);
    }

    static LegacyBorrower borrower(String id) {
        LegacyBorrower b = new LegacyBorrower();
        b.setBorrowerId(id);
        b.setFirstName("James");
        b.setLastName("Mitchell");
        b.setMiddleInitial("R");
        b.setSsnEncrypted("ENC_XXX_001");
        b.setDateOfBirth("03/12/1985");
        b.setAddressLine1("742 Elm Street");
        b.setCity("Springfield");
        b.setStateCode("IL");
        b.setZipCode("62701");
        b.setPhoneNumber("217-555-0142");
        b.setEmail("james@example.com");
        b.setCreditScore("742");
        b.setEmploymentStatus("EMPLOYED");
        b.setAnnualIncome("125,000.00");
        b.setStatusCode("ACT");
        b.setCreatedDate("01/10/2019");
        b.setUpdatedDate("11/20/2025");
        return b;
    }

    static LegacyLoanProduct product(String code) {
        LegacyLoanProduct p = new LegacyLoanProduct();
        p.setProductCode(code);
        p.setDescription("30-Year Fixed Rate Mortgage");
        p.setTypeCode("FXD");
        p.setTermMonths("360");
        p.setRateType("FIXED");
        p.setMinAmount("50,000");
        p.setMaxAmount("766,550");
        p.setStatusCode("ACT");
        p.setEffectiveDate("01/01/2015");
        p.setExpirationDate(null);
        return p;
    }

    static LegacyLoanAccount account(String number, String borrowerId, String productCode) {
        LegacyLoanAccount a = new LegacyLoanAccount();
        a.setLoanAccountNumber(number);
        a.setBorrowerId(borrowerId);
        a.setBorrowerFirstName("James");
        a.setBorrowerLastName("Mitchell");
        a.setProductCode(productCode);
        a.setOriginalAmount("285,000");
        a.setCurrentBalance("271,432.56");
        a.setInterestRate("4.750");
        a.setTermMonths("360");
        a.setMonthlyPayment("1,487.02");
        a.setOriginationDate("02/15/2019");
        a.setMaturityDate("03/01/2049");
        a.setFirstPaymentDate("04/01/2019");
        a.setNextPaymentDate("01/01/2026");
        a.setStatusCode("ACT");
        a.setDelinquencyDays("0");
        a.setEscrowBalance("3,245.67");
        a.setLtvPercent("78.50");
        a.setPropertyAddress("742 Elm Street");
        a.setPropertyCity("Springfield");
        a.setPropertyState("IL");
        a.setPropertyZip("62701");
        a.setPropertyType("SFR");
        a.setAppraisedValue("365,000");
        a.setCreatedDate("02/15/2019");
        a.setUpdatedDate("12/01/2025");
        return a;
    }

    static LegacyPayment payment(String seq, String accountNumber) {
        LegacyPayment p = new LegacyPayment();
        p.setPaymentSequenceNumber(seq);
        p.setLoanAccountNumber(accountNumber);
        p.setPaymentDate("12/15/2025");
        p.setTotalAmount("1,487.02");
        p.setPrincipalAmount("456.78");
        p.setInterestAmount("1,074.69");
        p.setEscrowAmount("355.55");
        p.setLateFee("0.00");
        p.setTypeCode("REG");
        p.setStatusCode("PST");
        p.setReceivedDate("12/15/2025");
        p.setProcessedDate("12/16/2025");
        p.setCreatedDate("12/15/2025");
        p.setUpdatedDate("12/16/2025");
        return p;
    }
}
