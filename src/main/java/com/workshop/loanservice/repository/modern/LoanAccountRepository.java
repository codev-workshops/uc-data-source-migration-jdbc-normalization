package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.LoanAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LoanAccountRepository extends JpaRepository<LoanAccount, Long> {

    boolean existsByAccountNumber(String accountNumber);

    Optional<LoanAccount> findByAccountNumber(String accountNumber);

    @Query("select la from LoanAccount la join fetch la.borrower join fetch la.product order by la.id")
    List<LoanAccount> findAllWithBorrowerAndProduct();

    @Query("select la from LoanAccount la join fetch la.borrower join fetch la.product "
            + "where la.accountNumber = :accountNumber")
    Optional<LoanAccount> findByAccountNumberWithBorrowerAndProduct(@Param("accountNumber") String accountNumber);

    @Query("select la from LoanAccount la join fetch la.borrower b join fetch la.product "
            + "where b.externalId = :externalId order by la.id")
    List<LoanAccount> findByBorrowerExternalIdWithProduct(@Param("externalId") String externalId);
}
