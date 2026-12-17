package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.Payment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    boolean existsByExternalId(String externalId);

    @EntityGraph(attributePaths = {"loanAccount"})
    List<Payment> findByLoanAccountAccountNumberOrderByPaymentDateDesc(String accountNumber);

    @Query("select coalesce(sum(p.totalAmount), 0) from Payment p")
    BigDecimal sumTotalAmount();
}
