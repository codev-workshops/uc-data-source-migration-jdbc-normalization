package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.DisplayNamed;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.Payment;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Maps typed modern entities to the unchanged API DTOs. No string parsing: values are already typed;
 * dates are only formatted to the API's MM/dd/yyyy and enums rendered via their display names.
 * Null handling mirrors the legacy API (null amount → 0, null code → "Unknown").
 */
@Component
public class ModernDtoMapper {

    static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    static final String UNKNOWN = "Unknown";

    public LoanSummaryDto toLoanSummary(LoanAccount account) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(account.getAccountNumber());
        Borrower borrower = account.getBorrower();
        dto.setBorrowerName(borrower.getFirstName() + " " + borrower.getLastName());
        dto.setProductDescription(account.getProduct().getName());
        dto.setOriginalAmount(orZero(account.getOriginalAmount()));
        dto.setCurrentBalance(orZero(account.getCurrentBalance()));
        dto.setInterestRate(orZero(account.getInterestRate()));
        dto.setMonthlyPayment(orZero(account.getMonthlyPayment()));
        dto.setStatus(display(account.getStatus()));
        dto.setOriginationDate(format(account.getOriginationDate()));
        dto.setPropertyAddress(account.getPropertyAddress() + ", " + account.getPropertyCity()
                + ", " + account.getPropertyState() + " " + account.getPropertyZip());
        dto.setPropertyType(display(account.getPropertyType()));
        return dto;
    }

    public BorrowerDto toBorrowerDto(Borrower borrower) {
        BorrowerDto dto = new BorrowerDto();
        dto.setId(borrower.getExternalId());
        String middle = borrower.getMiddleInitial() != null ? " " + borrower.getMiddleInitial() + "." : "";
        dto.setFullName(borrower.getFirstName() + middle + " " + borrower.getLastName());
        dto.setEmail(borrower.getEmail());
        dto.setPhone(borrower.getPhone());
        dto.setCity(borrower.getCity());
        dto.setState(borrower.getState());
        dto.setCreditScore(borrower.getCreditScore());
        dto.setEmploymentStatus(borrower.getEmploymentStatus());
        return dto;
    }

    public PaymentDto toPaymentDto(Payment payment) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(payment.getExternalRef());
        dto.setLoanAccountNumber(payment.getLoanAccount().getAccountNumber());
        dto.setPaymentDate(format(payment.getPaymentDate()));
        dto.setTotalAmount(orZero(payment.getTotalAmount()));
        dto.setPrincipalAmount(orZero(payment.getPrincipalAmount()));
        dto.setInterestAmount(orZero(payment.getInterestAmount()));
        dto.setEscrowAmount(orZero(payment.getEscrowAmount()));
        dto.setLateFee(orZero(payment.getLateFee()));
        dto.setType(display(payment.getType()));
        dto.setStatus(display(payment.getStatus()));
        return dto;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String format(LocalDate date) {
        return date != null ? date.format(API_DATE) : null;
    }

    private static String display(DisplayNamed value) {
        return value != null ? value.getDisplayName() : UNKNOWN;
    }
}
