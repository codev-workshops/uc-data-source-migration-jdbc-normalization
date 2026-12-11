package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanProduct;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;
import com.workshop.loanservice.entity.modern.PropertyType;

import java.math.BigDecimal;
import java.time.LocalDate;

final class ModernFixtures {

    private ModernFixtures() {
    }

    static Borrower borrower() {
        Borrower b = new Borrower();
        b.setExternalId("B-10001");
        b.setFirstName("James");
        b.setMiddleInitial("R");
        b.setLastName("Mitchell");
        b.setEmail("james@example.com");
        b.setPhone("217-555-0142");
        b.setCity("Springfield");
        b.setState("IL");
        b.setCreditScore(742);
        b.setEmploymentStatus("EMPLOYED");
        return b;
    }

    static LoanAccount account() {
        LoanProduct product = new LoanProduct();
        product.setCode("FXD30");
        product.setName("30-Year Fixed Rate Mortgage");
        LoanAccount a = new LoanAccount();
        a.setAccountNumber("LN-2019-00142");
        a.setBorrower(borrower());
        a.setProduct(product);
        a.setOriginalAmount(new BigDecimal("285000.00"));
        a.setCurrentBalance(new BigDecimal("271432.56"));
        a.setInterestRate(new BigDecimal("4.750"));
        a.setMonthlyPayment(new BigDecimal("1487.02"));
        a.setStatus(LoanStatus.ACTIVE);
        a.setOriginationDate(LocalDate.of(2019, 2, 15));
        a.setPropertyAddress("742 Elm Street");
        a.setPropertyCity("Springfield");
        a.setPropertyState("IL");
        a.setPropertyZip("62701");
        a.setPropertyType(PropertyType.SINGLE_FAMILY);
        return a;
    }

    static Payment payment() {
        Payment p = new Payment();
        p.setExternalRef("PMT-2025120001");
        p.setLoanAccount(account());
        p.setPaymentDate(LocalDate.of(2025, 12, 15));
        p.setTotalAmount(new BigDecimal("1487.02"));
        p.setPrincipalAmount(new BigDecimal("456.78"));
        p.setInterestAmount(new BigDecimal("1074.69"));
        p.setEscrowAmount(new BigDecimal("355.55"));
        p.setLateFee(new BigDecimal("0.00"));
        p.setType(PaymentType.REGULAR);
        p.setStatus(PaymentStatus.NSF);
        return p;
    }
}
