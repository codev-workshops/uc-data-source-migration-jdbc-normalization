package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.LoanAccount;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface LoanAccountRepository extends JpaRepository<LoanAccount, Long> {

    @EntityGraph(attributePaths = {"borrower", "product"})
    List<LoanAccount> findAllByOrderByIdAsc();

    @EntityGraph(attributePaths = {"borrower", "product"})
    Optional<LoanAccount> findByAccountNumber(String accountNumber);

    @EntityGraph(attributePaths = {"borrower", "product"})
    List<LoanAccount> findByBorrowerExternalIdOrderByIdAsc(String borrowerExternalId);

    @Query("select coalesce(sum(a.originalAmount), 0) from LoanAccount a")
    BigDecimal sumOriginalAmount();

    @Query("select coalesce(sum(a.currentBalance), 0) from LoanAccount a")
    BigDecimal sumCurrentBalance();
}
