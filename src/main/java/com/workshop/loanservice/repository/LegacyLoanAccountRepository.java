package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LegacyLoanAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/**
 * Amount and rate columns in CDW_LN_ACCT are VARCHAR (e.g. '271,432.56'), so
 * numeric comparisons strip commas and CAST to DECIMAL in SQL. Values that are
 * not numeric after stripping commas ('N/A', blank, NULL) convert to NULL and
 * therefore never match a threshold and sort last. See DATA_BUG_ANALYSIS.md.
 */
@Repository
public interface LegacyLoanAccountRepository extends JpaRepository<LegacyLoanAccount, String> {

    String CURR_BAL_NUMERIC = "CASE WHEN REGEXP_LIKE(REPLACE(TRIM(LN_CURR_BAL), ',', ''), '^-?[0-9]+(\\.[0-9]+)?$')"
            + " THEN CAST(REPLACE(TRIM(LN_CURR_BAL), ',', '') AS DECIMAL(15,2)) END";

    String ORIG_AMT_NUMERIC = "CASE WHEN REGEXP_LIKE(REPLACE(TRIM(LN_ORIG_AMT), ',', ''), '^-?[0-9]+(\\.[0-9]+)?$')"
            + " THEN CAST(REPLACE(TRIM(LN_ORIG_AMT), ',', '') AS DECIMAL(15,2)) END";

    String INT_RT_NUMERIC = "CASE WHEN REGEXP_LIKE(REPLACE(TRIM(LN_INT_RT), ',', ''), '^-?[0-9]+(\\.[0-9]+)?$')"
            + " THEN CAST(REPLACE(TRIM(LN_INT_RT), ',', '') AS DECIMAL(8,3)) END";

    List<LegacyLoanAccount> findByBorrowerId(String borrowerId);

    List<LegacyLoanAccount> findByStatusCode(String statusCode);

    List<LegacyLoanAccount> findByProductCode(String productCode);

    @Query(value = "SELECT * FROM CDW_LN_ACCT WHERE " + CURR_BAL_NUMERIC + " > :min",
            nativeQuery = true)
    List<LegacyLoanAccount> findByCurrentBalanceGreaterThan(@Param("min") BigDecimal min);

    @Query(value = "SELECT * FROM CDW_LN_ACCT ORDER BY " + CURR_BAL_NUMERIC + " DESC NULLS LAST, LN_ACCT_NBR",
            nativeQuery = true)
    List<LegacyLoanAccount> findAllByOrderByCurrentBalanceDesc();

    @Query(value = "SELECT * FROM CDW_LN_ACCT WHERE " + ORIG_AMT_NUMERIC + " > :min",
            nativeQuery = true)
    List<LegacyLoanAccount> findByOriginalAmountGreaterThan(@Param("min") BigDecimal min);

    @Query(value = "SELECT * FROM CDW_LN_ACCT WHERE " + INT_RT_NUMERIC + " > :min",
            nativeQuery = true)
    List<LegacyLoanAccount> findByInterestRateGreaterThan(@Param("min") BigDecimal min);
}
