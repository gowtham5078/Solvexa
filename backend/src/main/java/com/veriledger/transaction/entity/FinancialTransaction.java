package com.veriledger.transaction.entity;

import com.veriledger.identity.entity.User;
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
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "financial_transactions")
public class FinancialTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "initiated_by", nullable = false, updatable = false)
    private User initiatedBy;

    @Column(name = "idempotency_key", nullable = false, unique = true, updatable = false, length = 128)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, updatable = false, length = 20)
    private TransactionType transactionType;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransactionStatus status;

    @Column(name = "reference_info", updatable = false, length = 255)
    private String referenceInfo;

    @Column(name = "reversed_transaction_id", unique = true, updatable = false)
    private UUID reversedTransactionId;

    @Column(name = "corrected_from_transaction_id", updatable = false)
    private UUID correctedFromTransactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "posted_at", updatable = false)
    private Instant postedAt;

    protected FinancialTransaction() {
    }

    public FinancialTransaction(
            User initiatedBy,
            String idempotencyKey,
            TransactionType transactionType,
            long amountMinor,
            String currency,
            TransactionStatus status) {
        this(initiatedBy, idempotencyKey, transactionType, amountMinor, currency, status, null, null, null);
    }

    public FinancialTransaction(
            User initiatedBy,
            String idempotencyKey,
            TransactionType transactionType,
            long amountMinor,
            String currency,
            TransactionStatus status,
            String referenceInfo,
            UUID reversedTransactionId,
            UUID correctedFromTransactionId) {
        this.initiatedBy = initiatedBy;
        this.idempotencyKey = idempotencyKey;
        this.transactionType = transactionType;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.referenceInfo = referenceInfo;
        this.reversedTransactionId = reversedTransactionId;
        this.correctedFromTransactionId = correctedFromTransactionId;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.status == TransactionStatus.COMPLETED && this.postedAt == null) {
            this.postedAt = this.createdAt;
        }
    }

    @PreUpdate
    @PreRemove
    void preventCompletedMutation() {
        if (this.status == TransactionStatus.COMPLETED) {
            throw new IllegalStateException("Completed financial transactions are immutable and cannot be modified or deleted");
        }
    }

    public UUID getId() {
        return id;
    }

    public User getInitiatedBy() {
        return initiatedBy;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public TransactionType getTransactionType() {
        return transactionType;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public void setStatus(TransactionStatus status) {
        this.status = status;
    }

    public String getReferenceInfo() {
        return referenceInfo;
    }

    public UUID getReversedTransactionId() {
        return reversedTransactionId;
    }

    public UUID getCorrectedFromTransactionId() {
        return correctedFromTransactionId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPostedAt() {
        return postedAt;
    }
}
