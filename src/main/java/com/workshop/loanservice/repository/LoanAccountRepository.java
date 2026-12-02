package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LoanAccount;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Every finder loads the borrower and product in the same query, so building a DTO needs no extra query. */
@Repository
public interface LoanAccountRepository extends JpaRepository<LoanAccount, Long> {

    /** In {@code id} order, which the migration assigns in legacy row order: the order the API has always listed. */
    @EntityGraph(attributePaths = {"borrower", "product"})
    List<LoanAccount> findAllByOrderByIdAsc();

    @EntityGraph(attributePaths = {"borrower", "product"})
    Optional<LoanAccount> findByAccountNumber(String accountNumber);

    @EntityGraph(attributePaths = {"borrower", "product"})
    List<LoanAccount> findByBorrowerExternalIdOrderByIdAsc(String borrowerExternalId);
}
