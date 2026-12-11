package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    boolean existsByExternalRef(String externalRef);

    Optional<Payment> findByExternalRef(String externalRef);

    @Query("select p from Payment p join fetch p.loanAccount order by p.id")
    List<Payment> findAllWithLoanAccount();

    @Query("select p from Payment p join fetch p.loanAccount la "
            + "where la.accountNumber = :accountNumber order by p.paymentDate desc, p.id asc")
    List<Payment> findByLoanAccountNumberOrderByPaymentDateDesc(@Param("accountNumber") String accountNumber);
}
