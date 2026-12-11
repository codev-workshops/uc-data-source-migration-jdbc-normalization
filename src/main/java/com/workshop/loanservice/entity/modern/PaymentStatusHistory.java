package com.workshop.loanservice.entity.modern;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** Append-only audit row for Payment status changes. */
@Entity
@Table(name = "payment_status_history")
public class PaymentStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private Payment payment;

    @Column(name = "old_status", length = 15)
    private String oldStatus;

    @Column(name = "new_status", length = 15)
    private String newStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20)
    private StatusEventType eventType;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    protected PaymentStatusHistory() {
    }

    public PaymentStatusHistory(Payment payment, String oldStatus, String newStatus,
                             StatusEventType eventType, LocalDateTime changedAt) {
        this.payment = payment;
        this.oldStatus = oldStatus;
        this.newStatus = newStatus;
        this.eventType = eventType;
        this.changedAt = changedAt;
    }

    public Long getId() {
        return id;
    }

    public Payment getPayment() {
        return payment;
    }

    public String getOldStatus() {
        return oldStatus;
    }

    public String getNewStatus() {
        return newStatus;
    }

    public StatusEventType getEventType() {
        return eventType;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }
}
