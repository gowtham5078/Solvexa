package com.veriledger.ledger.entity;

import com.veriledger.transaction.entity.FinancialTransaction;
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
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false, updatable = false)
    private FinancialTransaction transaction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ledger_account_id", nullable = false, updatable = false)
    private LedgerAccount ledgerAccount;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_side", nullable = false, updatable = false, length = 10)
    private EntrySide entrySide;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(name = "ledger_sequence", nullable = false, unique = true, updatable = false)
    private long ledgerSequence;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "posted_at", nullable = false, updatable = false)
    private Instant postedAt;

    protected LedgerEntry() {
    }

    public LedgerEntry(
            FinancialTransaction transaction,
            LedgerAccount ledgerAccount,
            EntrySide entrySide,
            long amountMinor) {
        this(transaction, ledgerAccount, entrySide, amountMinor,
                ledgerAccount != null ? ledgerAccount.getCurrency() : null, null);
    }

    public LedgerEntry(
            FinancialTransaction transaction,
            LedgerAccount ledgerAccount,
            EntrySide entrySide,
            long amountMinor,
            String currency,
            Instant postedAt) {
        this(transaction, ledgerAccount, entrySide, amountMinor, 0L, currency, postedAt);
    }

    public LedgerEntry(
            FinancialTransaction transaction,
            LedgerAccount ledgerAccount,
            EntrySide entrySide,
            long amountMinor,
            long ledgerSequence,
            String currency,
            Instant postedAt) {
        this.transaction = transaction;
        this.ledgerAccount = ledgerAccount;
        this.entrySide = entrySide;
        this.amountMinor = amountMinor;
        this.ledgerSequence = ledgerSequence;
        this.currency = currency;
        this.postedAt = postedAt;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.postedAt == null) {
            this.postedAt = this.createdAt;
        }
        if (this.currency == null && this.ledgerAccount != null) {
            this.currency = this.ledgerAccount.getCurrency();
        }
    }

    @PreUpdate
    @PreRemove
    void rejectMutation() {
        throw new IllegalStateException("Posted ledger entries are immutable and cannot be modified or deleted");
    }

    public UUID getId() {
        return id;
    }

    public FinancialTransaction getTransaction() {
        return transaction;
    }

    public LedgerAccount getLedgerAccount() {
        return ledgerAccount;
    }

    public EntrySide getEntrySide() {
        return entrySide;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public long getLedgerSequence() {
        return ledgerSequence;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPostedAt() {
        return postedAt;
    }
}
