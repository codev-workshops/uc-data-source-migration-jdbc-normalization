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

/** Append-only audit row for LoanAccount status changes. */
@Entity
@Table(name = "loan_account_status_history")
public class LoanAccountStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_account_id", nullable = false)
    private LoanAccount loanAccount;

    @Column(name = "old_status", length = 15)
    private String oldStatus;

    @Column(name = "new_status", length = 15)
    private String newStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20)
    private StatusEventType eventType;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    protected LoanAccountStatusHistory() {
    }

    public LoanAccountStatusHistory(LoanAccount loanAccount, String oldStatus, String newStatus,
                             StatusEventType eventType, LocalDateTime changedAt) {
        this.loanAccount = loanAccount;
        this.oldStatus = oldStatus;
        this.newStatus = newStatus;
        this.eventType = eventType;
        this.changedAt = changedAt;
    }

    public Long getId() {
        return id;
    }

    public LoanAccount getLoanAccount() {
        return loanAccount;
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
