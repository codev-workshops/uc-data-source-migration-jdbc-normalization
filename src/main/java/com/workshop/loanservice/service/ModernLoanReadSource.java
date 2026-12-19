package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Reads the modern normalized tables and maps them to the API DTOs (read mode MODERN).
 *
 * The API contract is unchanged from the legacy implementation: dates are rendered as
 * MM/dd/yyyy strings and status/type values use the same title-case labels.
 */
@Component
@Transactional(readOnly = true)
public class ModernLoanReadSource implements LoanReadSource {

    private static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    private final BorrowerRepository borrowerRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    public ModernLoanReadSource(BorrowerRepository borrowerRepository,
                       LoanAccountRepository loanAccountRepository,
                       PaymentRepository paymentRepository) {
        this.borrowerRepository = borrowerRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
    }

    @Override
    public List<LoanSummaryDto> getAllLoans() {
        return loanAccountRepository.findAll(Sort.by("id")).stream()
                .map(this::toLoanSummary)
                .toList();
    }

    @Override
    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        LoanAccount acct = loanAccountRepository.findByAccountNumber(loanAccountNumber)
                .orElseThrow(() -> new RuntimeException("Loan not found: " + loanAccountNumber));
        return toLoanSummary(acct);
    }

    @Override
    public List<BorrowerDto> getAllBorrowers() {
        return borrowerRepository.findAll(Sort.by("id")).stream()
                .map(this::toBorrowerDto)
                .toList();
    }

    @Override
    public BorrowerDto getBorrowerById(String borrowerId) {
        Borrower borrower = borrowerRepository.findByExternalId(borrowerId)
                .orElseThrow(() -> new RuntimeException("Borrower not found: " + borrowerId));
        BorrowerDto dto = toBorrowerDto(borrower);
        dto.setLoans(loanAccountRepository.findByBorrowerOrderByIdAsc(borrower).stream()
                .map(this::toLoanSummary)
                .toList());
        return dto;
    }

    @Override
    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return paymentRepository.findByLoanAccountAccountNumberOrderByPaymentDateDescIdDesc(loanAccountNumber)
                .stream()
                .map(this::toPaymentDto)
                .toList();
    }

    private LoanSummaryDto toLoanSummary(LoanAccount acct) {
        Borrower borrower = acct.getBorrower();
        LoanProduct product = acct.getProduct();
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(acct.getAccountNumber());
        dto.setBorrowerName(borrower.getFirstName() + " " + borrower.getLastName());
        dto.setProductDescription(product.getName());
        dto.setOriginalAmount(zeroIfNull(acct.getOriginalAmount()));
        dto.setCurrentBalance(zeroIfNull(acct.getCurrentBalance()));
        dto.setInterestRate(zeroIfNull(acct.getInterestRate()));
        dto.setMonthlyPayment(zeroIfNull(acct.getMonthlyPayment()));
        dto.setStatus(loanStatusLabel(acct.getStatus()));
        dto.setOriginationDate(formatDate(acct.getOriginationDate()));
        dto.setPropertyAddress(acct.getPropertyAddress() + ", " + acct.getPropertyCity()
                + ", " + acct.getPropertyState() + " " + acct.getPropertyZip());
        dto.setPropertyType(propertyTypeLabel(acct.getPropertyType()));
        return dto;
    }

    private BorrowerDto toBorrowerDto(Borrower borrower) {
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

    private PaymentDto toPaymentDto(Payment pmt) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(pmt.getExternalId());
        dto.setLoanAccountNumber(pmt.getLoanAccount().getAccountNumber());
        dto.setPaymentDate(formatDate(pmt.getPaymentDate()));
        dto.setTotalAmount(zeroIfNull(pmt.getTotalAmount()));
        dto.setPrincipalAmount(zeroIfNull(pmt.getPrincipalAmount()));
        dto.setInterestAmount(zeroIfNull(pmt.getInterestAmount()));
        dto.setEscrowAmount(zeroIfNull(pmt.getEscrowAmount()));
        dto.setLateFee(zeroIfNull(pmt.getLateFee()));
        dto.setType(paymentTypeLabel(pmt.getType()));
        dto.setStatus(paymentStatusLabel(pmt.getStatus()));
        return dto;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String formatDate(LocalDate date) {
        return date != null ? date.format(API_DATE) : null;
    }

    private static String loanStatusLabel(String status) {
        if (status == null) return "Unknown";
        return switch (status) {
            case "ACTIVE" -> "Active";
            case "CLOSED" -> "Closed";
            case "DEFAULT" -> "Default";
            case "FORBEARANCE" -> "Forbearance";
            default -> status;
        };
    }

    private static String propertyTypeLabel(String type) {
        if (type == null) return "Unknown";
        return switch (type) {
            case "Single Family" -> "Single Family Residence";
            case "Multi-Family" -> "Multi-Family Residence";
            default -> type;
        };
    }

    private static String paymentTypeLabel(String type) {
        if (type == null) return "Unknown";
        return switch (type) {
            case "REGULAR" -> "Regular";
            case "EXTRA" -> "Extra";
            case "PARTIAL" -> "Partial";
            case "PREPAYMENT" -> "Prepayment";
            default -> type;
        };
    }

    private static String paymentStatusLabel(String status) {
        if (status == null) return "Unknown";
        return switch (status) {
            case "POSTED" -> "Posted";
            case "REVERSED" -> "Reversed";
            case "NSF" -> "Non-Sufficient Funds";
            case "PENDING" -> "Pending";
            default -> status;
        };
    }
}
