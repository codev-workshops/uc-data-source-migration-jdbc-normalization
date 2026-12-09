package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LegacyPayment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LegacyPaymentRepository extends JpaRepository<LegacyPayment, String> {

    List<LegacyPayment> findByLoanAccountNumber(String loanAccountNumber);

    List<LegacyPayment> findByLoanAccountNumberAndTypeCode(String loanAccountNumber, String typeCode);

    List<LegacyPayment> findByLoanAccountNumberOrderByPaymentDateDesc(String loanAccountNumber);

    Page<LegacyPayment> findByLoanAccountNumber(String loanAccountNumber, Pageable pageable);

    Page<LegacyPayment> findByLoanAccountNumberAndTypeCode(String loanAccountNumber, String typeCode, Pageable pageable);

    // PMT_DT is stored as MM/DD/YYYY in CDW_PMT_HIST; normalize to YYYY-MM-DD for range comparisons.
    @Query("SELECT p FROM LegacyPayment p "
            + "WHERE p.loanAccountNumber = :loanId "
            + "AND (:type IS NULL OR p.typeCode = :type) "
            + "AND (:from IS NULL OR CONCAT(SUBSTRING(p.paymentDate, 7, 4), '-', SUBSTRING(p.paymentDate, 1, 2), '-', SUBSTRING(p.paymentDate, 4, 2)) >= :from) "
            + "AND (:to IS NULL OR CONCAT(SUBSTRING(p.paymentDate, 7, 4), '-', SUBSTRING(p.paymentDate, 1, 2), '-', SUBSTRING(p.paymentDate, 4, 2)) <= :to)")
    Page<LegacyPayment> findFilteredPayments(
            @Param("loanId") String loanId,
            @Param("type") String type,
            @Param("from") String from,
            @Param("to") String to,
            Pageable pageable);
}
