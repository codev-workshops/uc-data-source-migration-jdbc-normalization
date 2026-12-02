package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanStatus;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.entity.PaymentStatus;
import com.workshop.loanservice.entity.PaymentType;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The loan API on the typed MODERN schema ({@code mode=modern}). No parsing: values are copied as typed, dates
 * are formatted as {@code MM/dd/yyyy} and enums become the labels the API has always returned. The only output
 * differences from the legacy service are the approved ID1 (amounts at column scale) and ID2 (real date order).
 */
@Transactional(readOnly = true)
public class LoanService implements LoanOperations {

    static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    static final String UNKNOWN = "Unknown";

    private final BorrowerRepository borrowerRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    public LoanService(BorrowerRepository borrowerRepository, LoanAccountRepository loanAccountRepository,
                       PaymentRepository paymentRepository) {
        this.borrowerRepository = borrowerRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
    }

    @Override
    public List<LoanSummaryDto> getAllLoans() {
        return loanAccountRepository.findAllByOrderByIdAsc().stream().map(this::toLoanSummary).collect(Collectors.toList());
    }

    @Override
    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        return loanAccountRepository.findByAccountNumber(loanAccountNumber)
                .map(this::toLoanSummary)
                .orElseThrow(() -> new RuntimeException("Loan not found: " + loanAccountNumber));
    }

    @Override
    public List<BorrowerDto> getAllBorrowers() {
        return borrowerRepository.findAllByOrderByIdAsc().stream().map(this::toBorrowerDto).collect(Collectors.toList());
    }

    @Override
    public BorrowerDto getBorrowerById(String borrowerId) {
        Borrower borrower = borrowerRepository.findByExternalId(borrowerId)
                .orElseThrow(() -> new RuntimeException("Borrower not found: " + borrowerId));
        BorrowerDto dto = toBorrowerDto(borrower);
        dto.setLoans(loanAccountRepository.findByBorrowerExternalIdOrderByIdAsc(borrowerId).stream()
                .map(this::toLoanSummary).collect(Collectors.toList()));
        return dto;
    }

    @Override
    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return paymentRepository.findByLoanAccountAccountNumberOrderByPaymentDateDescPaymentIdDesc(loanAccountNumber)
                .stream().map(this::toPaymentDto).collect(Collectors.toList());
    }

    private LoanSummaryDto toLoanSummary(LoanAccount loan) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(loan.getAccountNumber());
        dto.setBorrowerName(loan.getBorrower().getFirstName() + " " + loan.getBorrower().getLastName());
        dto.setProductDescription(loan.getProduct().getName());
        dto.setOriginalAmount(amount(loan.getOriginalAmount()));
        dto.setCurrentBalance(amount(loan.getCurrentBalance()));
        dto.setInterestRate(amount(loan.getInterestRate()));
        dto.setMonthlyPayment(amount(loan.getMonthlyPayment()));
        dto.setStatus(label(loan.getStatus()));
        dto.setOriginationDate(date(loan.getOriginationDate()));
        dto.setPropertyAddress(loan.getPropertyAddress() + ", " + loan.getPropertyCity()
                + ", " + loan.getPropertyState() + " " + loan.getPropertyZip());
        dto.setPropertyType(loan.getPropertyType() != null ? loan.getPropertyType() : UNKNOWN);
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

    private PaymentDto toPaymentDto(Payment payment) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(payment.getPaymentId());
        dto.setLoanAccountNumber(payment.getLoanAccount().getAccountNumber());
        dto.setPaymentDate(date(payment.getPaymentDate()));
        dto.setTotalAmount(amount(payment.getTotalAmount()));
        dto.setPrincipalAmount(amount(payment.getPrincipalAmount()));
        dto.setInterestAmount(amount(payment.getInterestAmount()));
        dto.setEscrowAmount(amount(payment.getEscrowAmount()));
        dto.setLateFee(amount(payment.getLateFee()));
        dto.setType(label(payment.getType()));
        dto.setStatus(label(payment.getStatus()));
        return dto;
    }

    /** A missing amount is returned as 0, as the API always has. */
    static BigDecimal amount(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    static String date(LocalDate value) {
        return value != null ? value.format(API_DATE) : null;
    }

    static String label(LoanStatus status) {
        if (status == null) {
            return UNKNOWN;
        }
        return switch (status) {
            case ACTIVE -> "Active";
            case CLOSED -> "Closed";
            case DEFAULT -> "Default";
            case FORBEARANCE -> "Forbearance";
        };
    }

    static String label(PaymentType type) {
        if (type == null) {
            return UNKNOWN;
        }
        return switch (type) {
            case REGULAR -> "Regular";
            case EXTRA -> "Extra";
            case PARTIAL -> "Partial";
            case PREPAYMENT -> "Prepayment";
        };
    }

    static String label(PaymentStatus status) {
        if (status == null) {
            return UNKNOWN;
        }
        return switch (status) {
            case POSTED -> "Posted";
            case REVERSED -> "Reversed";
            case NSF -> "Non-Sufficient Funds";
            case PENDING -> "Pending";
        };
    }
}
