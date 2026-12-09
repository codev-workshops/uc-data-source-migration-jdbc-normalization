package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.exception.LoanNotFoundException;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Service layer that reads from legacy tables and translates
 * cryptic legacy fields into clean DTOs.
 *
 * MIGRATION TASK: This service contains all the translation logic
 * between legacy string-typed fields and proper Java types.
 * When switching data sources, this layer needs to be updated
 * (or replaced) to read from the modern schema.
 */
@Service
public class LoanService {

    private final LegacyBorrowerRepository borrowerRepository;
    private final LegacyLoanAccountRepository loanAccountRepository;
    private final LegacyLoanProductRepository loanProductRepository;
    private final LegacyPaymentRepository paymentRepository;

    public LoanService(LegacyBorrowerRepository borrowerRepository,
                       LegacyLoanAccountRepository loanAccountRepository,
                       LegacyLoanProductRepository loanProductRepository,
                       LegacyPaymentRepository paymentRepository) {
        this.borrowerRepository = borrowerRepository;
        this.loanAccountRepository = loanAccountRepository;
        this.loanProductRepository = loanProductRepository;
        this.paymentRepository = paymentRepository;
    }

    public List<LoanSummaryDto> getAllLoans() {
        Map<String, LegacyLoanProduct> products = loanProductRepository.findAll()
                .stream()
                .collect(Collectors.toMap(LegacyLoanProduct::getProductCode, p -> p));

        return loanAccountRepository.findAll().stream()
                .map(acct -> toLoanSummary(acct, products.get(acct.getProductCode())))
                .collect(Collectors.toList());
    }

    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        LegacyLoanAccount acct = loanAccountRepository.findById(loanAccountNumber)
                .orElseThrow(() -> new RuntimeException("Loan not found: " + loanAccountNumber));
        LegacyLoanProduct product = loanProductRepository.findById(acct.getProductCode())
                .orElse(null);
        return toLoanSummary(acct, product);
    }

    public List<BorrowerDto> getAllBorrowers() {
        return borrowerRepository.findAll().stream()
                .map(this::toBorrowerDto)
                .collect(Collectors.toList());
    }

    public BorrowerDto getBorrowerById(String borrowerId) {
        LegacyBorrower borrower = borrowerRepository.findById(borrowerId)
                .orElseThrow(() -> new RuntimeException("Borrower not found: " + borrowerId));
        BorrowerDto dto = toBorrowerDto(borrower);

        // Attach loans for this borrower
        Map<String, LegacyLoanProduct> products = loanProductRepository.findAll()
                .stream()
                .collect(Collectors.toMap(LegacyLoanProduct::getProductCode, p -> p));
        List<LoanSummaryDto> loans = loanAccountRepository.findByBorrowerId(borrowerId)
                .stream()
                .map(acct -> toLoanSummary(acct, products.get(acct.getProductCode())))
                .collect(Collectors.toList());
        dto.setLoans(loans);

        return dto;
    }

    private static final DateTimeFormatter LEGACY_DATE_FORMAT = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    public Page<PaymentDto> getPaymentsByLoan(
            String loanAccountNumber,
            LocalDate fromDate,
            LocalDate toDate,
            String type,
            Pageable pageable) {
        loanAccountRepository.findById(loanAccountNumber)
                .orElseThrow(() -> new LoanNotFoundException(loanAccountNumber));

        String normalizedType = normalizePaymentType(type);
        Pageable effectivePageable = withDefaultPaymentSort(pageable);
        Comparator<PaymentDto> comparator = buildPaymentComparator(effectivePageable.getSort());

        List<LegacyPayment> payments = normalizedType != null
                ? paymentRepository.findByLoanAccountNumberAndTypeCode(loanAccountNumber, normalizedType)
                : paymentRepository.findByLoanAccountNumber(loanAccountNumber);

        List<PaymentDto> filteredAndSorted = payments.stream()
                .filter(pmt -> isWithinDateRange(pmt.getPaymentDate(), fromDate, toDate))
                .map(this::toPaymentDto)
                .sorted(comparator)
                .collect(Collectors.toList());

        int total = filteredAndSorted.size();
        int start = (int) Math.min(effectivePageable.getOffset(), total);
        int end = Math.min(start + effectivePageable.getPageSize(), total);
        return new PageImpl<>(filteredAndSorted.subList(start, end), effectivePageable, total);
    }

    private Pageable withDefaultPaymentSort(Pageable pageable) {
        Sort defaultSort = Sort.by(Sort.Direction.DESC, "paymentDate");
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, 20, defaultSort);
        }
        if (pageable.getSort().isUnsorted()) {
            return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), defaultSort);
        }
        return pageable;
    }

    private boolean isWithinDateRange(String legacyDate, LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null && toDate == null) {
            return true;
        }
        LocalDate parsed = parseLegacyDate(legacyDate);
        if (parsed == null) {
            return false;
        }
        if (fromDate != null && parsed.isBefore(fromDate)) {
            return false;
        }
        return toDate == null || !parsed.isAfter(toDate);
    }

    private LocalDate parseLegacyDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return LocalDate.parse(value.trim(), LEGACY_DATE_FORMAT);
    }

    private Comparator<PaymentDto> buildPaymentComparator(Sort sort) {
        Comparator<PaymentDto> combined = null;
        for (Sort.Order order : sort) {
            Comparator<PaymentDto> fieldComparator = comparatorForProperty(order.getProperty());
            if (order.isDescending()) {
                fieldComparator = fieldComparator.reversed();
            }
            combined = combined == null ? fieldComparator : combined.thenComparing(fieldComparator);
        }
        return combined != null
                ? combined
                : Comparator.comparing(dto -> parseLegacyDate(dto.getPaymentDate()),
                        Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private Comparator<PaymentDto> comparatorForProperty(String property) {
        return switch (property) {
            case "paymentDate" -> Comparator.comparing(
                    dto -> parseLegacyDate(dto.getPaymentDate()),
                    Comparator.nullsLast(Comparator.naturalOrder()));
            case "paymentId", "paymentSequenceNumber" -> Comparator.comparing(
                    PaymentDto::getPaymentId, Comparator.nullsLast(Comparator.naturalOrder()));
            case "loanAccountNumber" -> Comparator.comparing(
                    PaymentDto::getLoanAccountNumber, Comparator.nullsLast(Comparator.naturalOrder()));
            case "totalAmount" -> Comparator.comparing(
                    PaymentDto::getTotalAmount, Comparator.nullsLast(Comparator.naturalOrder()));
            case "principalAmount" -> Comparator.comparing(
                    PaymentDto::getPrincipalAmount, Comparator.nullsLast(Comparator.naturalOrder()));
            case "interestAmount" -> Comparator.comparing(
                    PaymentDto::getInterestAmount, Comparator.nullsLast(Comparator.naturalOrder()));
            case "escrowAmount" -> Comparator.comparing(
                    PaymentDto::getEscrowAmount, Comparator.nullsLast(Comparator.naturalOrder()));
            case "lateFee" -> Comparator.comparing(
                    PaymentDto::getLateFee, Comparator.nullsLast(Comparator.naturalOrder()));
            case "type", "typeCode" -> Comparator.comparing(
                    PaymentDto::getType, Comparator.nullsLast(Comparator.naturalOrder()));
            case "status", "statusCode" -> Comparator.comparing(
                    PaymentDto::getStatus, Comparator.nullsLast(Comparator.naturalOrder()));
            default -> throw new IllegalArgumentException("Unsupported sort property: " + property);
        };
    }

    private String normalizePaymentType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        return switch (type.trim().toUpperCase(Locale.ROOT)) {
            case "REG", "REGULAR" -> "REG";
            case "EXT", "EXTRA" -> "EXT";
            case "PRT", "PARTIAL" -> "PRT";
            case "PRE", "PREPAYMENT" -> "PRE";
            default -> throw new IllegalArgumentException("Unknown payment type: " + type);
        };
    }

    // =========================================================================
    // LEGACY TRANSLATION METHODS
    // These methods handle the messy conversion from legacy string fields
    // to proper types. After migration, these should be simplified or removed.
    // =========================================================================

    private LoanSummaryDto toLoanSummary(LegacyLoanAccount acct, LegacyLoanProduct product) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber(acct.getLoanAccountNumber());
        dto.setBorrowerName(acct.getBorrowerFirstName() + " " + acct.getBorrowerLastName());
        dto.setProductDescription(product != null ? product.getDescription() : acct.getProductCode());
        dto.setOriginalAmount(parseLegacyAmount(acct.getOriginalAmount()));
        dto.setCurrentBalance(parseLegacyAmount(acct.getCurrentBalance()));
        dto.setInterestRate(parseLegacyDecimal(acct.getInterestRate()));
        dto.setMonthlyPayment(parseLegacyAmount(acct.getMonthlyPayment()));
        dto.setStatus(expandStatusCode(acct.getStatusCode()));
        dto.setOriginationDate(acct.getOriginationDate());
        dto.setPropertyAddress(acct.getPropertyAddress() + ", " + acct.getPropertyCity()
                + ", " + acct.getPropertyState() + " " + acct.getPropertyZip());
        dto.setPropertyType(expandPropertyType(acct.getPropertyType()));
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
        dto.setCreditScore(parseLegacyInteger(borrower.getCreditScore()));
        dto.setEmploymentStatus(borrower.getEmploymentStatus());
        return dto;
    }

    private PaymentDto toPaymentDto(LegacyPayment pmt) {
        PaymentDto dto = new PaymentDto();
        dto.setPaymentId(pmt.getPaymentSequenceNumber());
        dto.setLoanAccountNumber(pmt.getLoanAccountNumber());
        dto.setPaymentDate(pmt.getPaymentDate());
        dto.setTotalAmount(parseLegacyAmount(pmt.getTotalAmount()));
        dto.setPrincipalAmount(parseLegacyAmount(pmt.getPrincipalAmount()));
        dto.setInterestAmount(parseLegacyAmount(pmt.getInterestAmount()));
        dto.setEscrowAmount(parseLegacyAmount(pmt.getEscrowAmount()));
        dto.setLateFee(parseLegacyAmount(pmt.getLateFee()));
        dto.setType(expandPaymentType(pmt.getTypeCode()));
        dto.setStatus(expandPaymentStatus(pmt.getStatusCode()));
        return dto;
    }

    /**
     * Parse legacy amount strings like "285,000" or "1,487.02" into BigDecimal.
     */
    private BigDecimal parseLegacyAmount(String amount) {
        if (amount == null || amount.isBlank()) return BigDecimal.ZERO;
        return new BigDecimal(amount.replace(",", ""));
    }

    private BigDecimal parseLegacyDecimal(String value) {
        if (value == null || value.isBlank()) return BigDecimal.ZERO;
        return new BigDecimal(value.trim());
    }

    private Integer parseLegacyInteger(String value) {
        if (value == null || value.isBlank()) return null;
        return Integer.parseInt(value.trim());
    }

    private String expandStatusCode(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "ACT" -> "Active";
            case "CLO" -> "Closed";
            case "DFT" -> "Default";
            case "FRB" -> "Forbearance";
            default -> code;
        };
    }

    private String expandPropertyType(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "SFR" -> "Single Family Residence";
            case "CND" -> "Condominium";
            case "MFR" -> "Multi-Family Residence";
            case "TWN" -> "Townhouse";
            default -> code;
        };
    }

    private String expandPaymentType(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "REG" -> "Regular";
            case "EXT" -> "Extra";
            case "PRT" -> "Partial";
            case "PRE" -> "Prepayment";
            default -> code;
        };
    }

    private String expandPaymentStatus(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "PST" -> "Posted";
            case "REV" -> "Reversed";
            case "NSF" -> "Non-Sufficient Funds";
            case "PND" -> "Pending";
            default -> code;
        };
    }
}
