package com.veriledger.snapshot.entity;

import com.veriledger.account.entity.Account;
import com.veriledger.ledger.entity.LedgerAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.util.UUID;

@Entity
@Immutable
@Table(name = "snapshot_balances")
public class SnapshotBalance {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id", nullable = false, updatable = false)
    private FinancialSnapshot snapshot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    private Account account;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ledger_account_id", nullable = false, updatable = false)
    private LedgerAccount ledgerAccount;

    @Column(name = "account_number", nullable = false, updatable = false, length = 32)
    private String accountNumber;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "total_credits_minor", nullable = false, updatable = false)
    private long totalCreditsMinor;

    @Column(name = "total_debits_minor", nullable = false, updatable = false)
    private long totalDebitsMinor;

    @Column(name = "balance_minor", nullable = false, updatable = false)
    private long balanceMinor;

    protected SnapshotBalance() {
    }

    public SnapshotBalance(
            UUID id,
            FinancialSnapshot snapshot,
            Account account,
            LedgerAccount ledgerAccount,
            String accountNumber,
            String currency,
            long totalCreditsMinor,
            long totalDebitsMinor,
            long balanceMinor) {
        this.id = id;
        this.snapshot = snapshot;
        this.account = account;
        this.ledgerAccount = ledgerAccount;
        this.accountNumber = accountNumber;
        this.currency = currency;
        this.totalCreditsMinor = totalCreditsMinor;
        this.totalDebitsMinor = totalDebitsMinor;
        this.balanceMinor = balanceMinor;
    }

    @PreUpdate
    @PreRemove
    void rejectMutation() {
        throw new IllegalStateException("Snapshot balances are immutable and cannot be modified or deleted");
    }

    public UUID getId() {
        return id;
    }

    public FinancialSnapshot getSnapshot() {
        return snapshot;
    }

    public Account getAccount() {
        return account;
    }

    public LedgerAccount getLedgerAccount() {
        return ledgerAccount;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public String getCurrency() {
        return currency;
    }

    public long getTotalCreditsMinor() {
        return totalCreditsMinor;
    }

    public long getTotalDebitsMinor() {
        return totalDebitsMinor;
    }

    public long getBalanceMinor() {
        return balanceMinor;
    }
}
