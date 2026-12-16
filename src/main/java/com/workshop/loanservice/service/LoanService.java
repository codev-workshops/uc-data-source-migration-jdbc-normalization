package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.entity.PropertyInfo;
import com.workshop.loanservice.migration.LegacyValueParser;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class LoanService {

    private final LegacyBorrowerRepository legacyBorrowerRepository;
    private final LegacyLoanAccountRepository legacyLoanAccountRepository;
    private final LegacyLoanProductRepository legacyLoanProductRepository;
    private final LegacyPaymentRepository legacyPaymentRepository;

    private final BorrowerRepository borrowerRepository;
    private final LoanAccountRepository loanAccountRepository;
    private final PaymentRepository paymentRepository;

    private final boolean modernSchemaEnabled;

    public LoanService(LegacyBorrowerRepository legacyBorrowerRepository,
                       LegacyLoanAccountRepository legacyLoanAccountRepository,
                       LegacyLoanProductRepository legacyLoanProductRepository,
                       LegacyPaymentRepository legacyPaymentRepository,
                       BorrowerRepository borrowerRepository,
                       LoanAccountRepository loanAccountRepository,
                       PaymentRepository paymentRepository,
                       @Value("${migration.modern-schema.enabled:false}") boolean modernSchemaEnabled) {
        this.legacyBorrowerRepository = legacyBorrowerRepository;
        this.legacyLoanAccountRepository = legacyLoanAccountRepository;
        this.legacyLoanProductRepository = legacyLoanProductRepository;
        this.legacyPaymentRepository = legacyPaymentRepository;
        this.borrowerRepository = borrowerRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.paymentRepository = paymentRepository;
        this.modernSchemaEnabled = modernSchemaEnabled;
    }

    @Transactional(readOnly = true)
    public List<LoanSummaryDto> getAllLoans() {
        if (modernSchemaEnabled) {
            return loanAccountRepository.findAll().stream()
                    .map(this::toLoanSummary)
                    .collect(Collectors.toList());
        }
        Map<String, LegacyLoanProduct> products = legacyLoanProductRepository.findAll()
                .stream()
                .collect(Collectors.toMap(LegacyLoanProduct::getProductCode, p -> p));

        return legacyLoanAccountRepository.findAll().stream()
                .map(acct -> toLoanSummary(acct, products.get(acct.getProductCode())))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        if (modernSchemaEnabled) {
            LoanAccount acct = loanAccountRepository.findByAccountNumber(loanAccountNumber)
                    .orElseThrow(() -> new ResourceNotFoundException("Loan not found: " + loanAccountNumber));
            return toLoanSummary(acct);
        }
        LegacyLoanAccount acct = legacyLoanAccountRepository.findById(loanAccountNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found: " + loanAccountNumber));
        LegacyLoanProduct product = legacyLoanProductRepository.findById(acct.getProductCode())
                .orElse(null);
        return toLoanSummary(acct, product);
    }

    @Transactional(readOnly = true)
    public List<BorrowerDto> getAllBorrowers() {
        if (modernSchemaEnabled) {
            return borrowerRepository.findAll().stream()
                    .map(this::toBorrowerDto)
                    .collect(Collectors.toList());
        }
        return legacyBorrowerRepository.findAll().stream()
                .map(this::toBorrowerDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public BorrowerDto getBorrowerById(String borrowerId) {
        if (modernSchemaEnabled) {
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
        LegacyBorrower borrower = legacyBorrowerRepository.findById(borrowerId)
                .orElseThrow(() -> new ResourceNotFoundException("Borrower not found: " + borrowerId));
        BorrowerDto dto = toBorrowerDto(borrower);

        Map<String, LegacyLoanProduct> products = legacyLoanProductRepository.findAll()
                .stream()
                .collect(Collectors.toMap(LegacyLoanProduct::getProductCode, p -> p));
        List<LoanSummaryDto> loans = legacyLoanAccountRepository.findByBorrowerId(borrowerId)
                .stream()
                .map(acct -> toLoanSummary(acct, products.get(acct.getProductCode())))
                .collect(Collectors.toList());
        dto.setLoans(loans);

        return dto;
    }

    @Transactional(readOnly = true)
    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        if (modernSchemaEnabled) {
            return loanAccountRepository.findByAccountNumber(loanAccountNumber)
                    .map(loan -> paymentRepository.findByLoanAccountIdOrderByPaymentDateDesc(loan.getId())
                            .stream()
                            .map(this::toPaymentDto)
                            .collect(Collectors.toList()))
                    .orElse(Collections.emptyList());
        }
        return legacyPaymentRepository.findByLoanAccountNumberOrderByPaymentDateDesc(loanAccountNumber)
                .stream()
                .map(this::toPaymentDto)
                .collect(Collectors.toList());
    }

    // =========================================================================
    // MODERN DTO MAPPERS
    // =========================================================================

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
        dto.setPrincipalAmount(pmt.getPrincipalAmount());
        dto.setInterestAmount(pmt.getInterestAmount());
        dto.setEscrowAmount(pmt.getEscrowAmount());
        dto.setLateFee(pmt.getLateFee());
        dto.setType(LegacyValueParser.normalizePaymentTypeForDto(pmt.getType()));
        dto.setStatus(LegacyValueParser.normalizePaymentStatusForDto(pmt.getStatus()));
        return dto;
    }

    // =========================================================================
    // LEGACY DTO MAPPERS
    // =========================================================================

    private LoanSummaryDto toLoanSummary(LegacyLoanAccount acct, LegacyLoanProduct product) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(acct.getLoanAccountNumber());
        dto.setBorrowerName(acct.getBorrowerFirstName() + " " + acct.getBorrowerLastName());
        dto.setProductDescription(product != null ? product.getDescription() : acct.getProductCode());
        dto.setOriginalAmount(LegacyValueParser.parseLegacyAmount(acct.getOriginalAmount()));
        dto.setCurrentBalance(LegacyValueParser.parseLegacyAmount(acct.getCurrentBalance()));
        dto.setInterestRate(LegacyValueParser.parseLegacyDecimal(acct.getInterestRate()));
        dto.setMonthlyPayment(LegacyValueParser.parseLegacyAmount(acct.getMonthlyPayment()));
        dto.setStatus(LegacyValueParser.expandStatusCode(acct.getStatusCode()));
        dto.setOriginationDate(acct.getOriginationDate());
        dto.setPropertyAddress(acct.getPropertyAddress() + ", " + acct.getPropertyCity()
                + ", " + acct.getPropertyState() + " " + acct.getPropertyZip());
        dto.setPropertyType(LegacyValueParser.expandPropertyType(acct.getPropertyType()));
        return dto;
    }

    private BorrowerDto toBorrowerDto(LegacyBorrower borrower) {
        BorrowerDto dto = new BorrowerDto();
        dto.setId(borrower.getBorrowerId());
        String middle = borrower.getMiddleInitial() != null ? " " + borrower.getMiddleInitial() + "." : "";
        dto.setFullName(borrower.getFirstName() + middle + " " + borrower.getLastName());
        dto.setEmail(borrower.getEmail());
        dto.setPhone(borrower.getPhoneNumber());
        dto.setCity(borrower.getCity());
        dto.setState(borrower.getStateCode());
        dto.setCreditScore(LegacyValueParser.parseLegacyInteger(borrower.getCreditScore()));
        dto.setEmploymentStatus(borrower.getEmploymentStatus());
        return dto;
    }

    private PaymentDto toPaymentDto(LegacyPayment pmt) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(pmt.getPaymentSequenceNumber());
        dto.setLoanAccountNumber(pmt.getLoanAccountNumber());
        dto.setPaymentDate(pmt.getPaymentDate());
        dto.setTotalAmount(LegacyValueParser.parseLegacyAmount(pmt.getTotalAmount()));
        dto.setPrincipalAmount(LegacyValueParser.parseLegacyAmount(pmt.getPrincipalAmount()));
        dto.setInterestAmount(LegacyValueParser.parseLegacyAmount(pmt.getInterestAmount()));
        dto.setEscrowAmount(LegacyValueParser.parseLegacyAmount(pmt.getEscrowAmount()));
        dto.setLateFee(LegacyValueParser.parseLegacyAmount(pmt.getLateFee()));
        dto.setType(LegacyValueParser.expandPaymentType(pmt.getTypeCode()));
        dto.setStatus(LegacyValueParser.expandPaymentStatus(pmt.getStatusCode()));
        return dto;
    }
}
