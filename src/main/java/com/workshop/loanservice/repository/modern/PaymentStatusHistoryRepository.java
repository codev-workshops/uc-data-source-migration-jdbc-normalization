package com.workshop.loanservice.repository.modern;

import com.workshop.loanservice.entity.modern.PaymentStatusHistory;
import com.workshop.loanservice.entity.modern.StatusEventType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface PaymentStatusHistoryRepository extends JpaRepository<PaymentStatusHistory, Long> {

    List<PaymentStatusHistory> findByPaymentIdOrderByIdAsc(Long paymentId);

    @Query("select count(p) from Payment p where not exists ("
            + "select h from PaymentStatusHistory h where h.payment = p and h.eventType = :eventType)")
    long countPaymentsWithoutEvent(StatusEventType eventType);
}
