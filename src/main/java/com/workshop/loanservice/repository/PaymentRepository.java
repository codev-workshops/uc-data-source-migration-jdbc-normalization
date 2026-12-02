package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByPaymentId(String paymentId);

    /** Newest first by the real date (ID2); the legacy payment ID breaks ties. */
    List<Payment> findByLoanAccountAccountNumberOrderByPaymentDateDescPaymentIdDesc(String accountNumber);
}
