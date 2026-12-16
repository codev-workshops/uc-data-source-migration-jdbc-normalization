package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.entity.PropertyInfo;
import com.workshop.loanservice.migration.LegacyValueParser;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class LoanService {

    private final BorrowerRepository borrowerRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    public LoanService(BorrowerRepository borrowerRepository,
                       LoanAccountRepository loanAccountRepository,
                       PaymentRepository paymentRepository) {
        this.borrowerRepository = borrowerRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
    }

    @Transactional(readOnly = true)
    public List<LoanSummaryDto> getAllLoans() {
        return loanAccountRepository.findAll().stream()
                .map(this::toLoanSummary)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        LoanAccount acct = loanAccountRepository.findByAccountNumber(loanAccountNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found: " + loanAccountNumber));
        return toLoanSummary(acct);
    }

    @Transactional(readOnly = true)
    public List<BorrowerDto> getAllBorrowers() {
        return borrowerRepository.findAll().stream()
                .map(this::toBorrowerDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public BorrowerDto getBorrowerById(String borrowerId) {
        Borrower borrower = borrowerRepository.findByExternalId(borrowerId)
                .orElseThrow(() -> new ResourceNotFoundException("Borrower not found: " + borrowerId));
        BorrowerDto dto = toBorrowerDto(borrower);
        List<LoanSummaryDto> loans = loanAccountRepository.findByBorrowerId(borrower.getId())
                .stream()
                .map(this::toLoanSummary)
                .collect(Collectors.toList());
        dto.setLoans(loans);
        return dto;
    }

    @Transactional(readOnly = true)
    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return loanAccountRepository.findByAccountNumber(loanAccountNumber)
                .map(loan -> paymentRepository.findByLoanAccountIdOrderByPaymentDateDesc(loan.getId())
                        .stream()
                        .map(this::toPaymentDto)
                        .collect(Collectors.toList()))
                .orElse(Collections.emptyList());
    }

    private LoanSummaryDto toLoanSummary(LoanAccount acct) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(acct.getAccountNumber());
        dto.setBorrowerName(acct.getBorrower().getFirstName() + " " + acct.getBorrower().getLastName());
        dto.setProductDescription(acct.getProduct() != null ? acct.getProduct().getName() : null);
        dto.setOriginalAmount(acct.getOriginalAmount());
        dto.setCurrentBalance(acct.getCurrentBalance());
        dto.setInterestRate(acct.getInterestRate());
        dto.setMonthlyPayment(acct.getMonthlyPayment());
        dto.setStatus(LegacyValueParser.normalizeLoanStatusForDto(acct.getStatus()));
        dto.setOriginationDate(LegacyValueParser.formatLegacyDate(acct.getOriginationDate()));
        PropertyInfo prop = acct.getProperty();
        if (prop != null) {
            dto.setPropertyAddress(prop.getAddress() + ", " + prop.getCity()
                    + ", " + prop.getState() + " " + prop.getZip());
            dto.setPropertyType(prop.getType() != null ? prop.getType() : "Unknown");
        } else {
            dto.setPropertyType("Unknown");
        }
        return dto;
    }

    private BorrowerDto toBorrowerDto(Borrower borrower) {
        BorrowerDto dto = new BorrowerDto();
        dto.setId(borrower.getExternalId());
        String mid = borrower.getMiddleInitial();
        String middle = (mid != null && !mid.isBlank()) ? " " + mid + "." : "";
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
        dto.setPaymentId(pmt.getExternalId() != null ? pmt.getExternalId() : String.valueOf(pmt.getId()));
        dto.setLoanAccountNumber(pmt.getLoanAccount().getAccountNumber());
        dto.setPaymentDate(LegacyValueParser.formatLegacyDate(pmt.getPaymentDate()));
        dto.setTotalAmount(pmt.getTotalAmount());
        dto.setPrincipalAmount(zeroIfNull(pmt.getPrincipalAmount()));
        dto.setInterestAmount(zeroIfNull(pmt.getInterestAmount()));
        dto.setEscrowAmount(zeroIfNull(pmt.getEscrowAmount()));
        dto.setLateFee(zeroIfNull(pmt.getLateFee()));
        dto.setType(LegacyValueParser.normalizePaymentTypeForDto(pmt.getType()));
        dto.setStatus(LegacyValueParser.normalizePaymentStatusForDto(pmt.getStatus()));
        return dto;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }
}
