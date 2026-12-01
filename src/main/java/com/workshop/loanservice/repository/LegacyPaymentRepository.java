package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LegacyPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/**
 * PMT_DT is a VARCHAR holding 'MM/DD/YYYY' and PMT_AMT a VARCHAR holding
 * comma-formatted amounts, so ordering/comparison must convert them in SQL.
 * See DATA_BUG_ANALYSIS.md.
 */
@Repository
public interface LegacyPaymentRepository extends JpaRepository<LegacyPayment, String> {

    /** PMT_DT 'MM/DD/YYYY' reordered to sortable ISO 'YYYY-MM-DD'. */
    String PMT_DT_ISO = "(SUBSTR(PMT_DT, 7, 4) || '-' || SUBSTR(PMT_DT, 1, 2) || '-' || SUBSTR(PMT_DT, 4, 2))";

    String PMT_AMT_NUMERIC = "CASE WHEN REGEXP_LIKE(REPLACE(TRIM(PMT_AMT), ',', ''), '^-?[0-9]+(\\.[0-9]+)?$')"
            + " THEN CAST(REPLACE(TRIM(PMT_AMT), ',', '') AS DECIMAL(15,2)) END";

    List<LegacyPayment> findByLoanAccountNumber(String loanAccountNumber);

    @Query(value = "SELECT * FROM CDW_PMT_HIST WHERE LN_ACCT_NBR = :loanAccountNumber"
            + " ORDER BY CASE WHEN REGEXP_LIKE(PMT_DT, '^[0-9]{2}/[0-9]{2}/[0-9]{4}$') THEN " + PMT_DT_ISO + " END"
            + " DESC NULLS LAST, PMT_SEQ_NBR DESC",
            nativeQuery = true)
    List<LegacyPayment> findByLoanAccountNumberOrderByPaymentDateDesc(
            @Param("loanAccountNumber") String loanAccountNumber);

    @Query(value = "SELECT * FROM CDW_PMT_HIST WHERE " + PMT_AMT_NUMERIC + " > :min",
            nativeQuery = true)
    List<LegacyPayment> findByTotalAmountGreaterThan(@Param("min") BigDecimal min);
}
