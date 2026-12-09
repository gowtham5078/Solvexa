package com.veriledger.ledger.dto;

import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccountType;
import com.veriledger.ledger.entity.LedgerEntry;

import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(
        UUID id,
        UUID transactionId,
        UUID ledgerAccountId,
        String ledgerAccountName,
        LedgerAccountType ledgerAccountType,
        UUID ownerAccountId,
        String ownerAccountNumber,
        EntrySide entrySide,
        long amountMinor,
        String currency,
        Instant createdAt,
        Instant postedAt
) {
    public static LedgerEntryResponse from(LedgerEntry entry) {
        var ledgerAccount = entry.getLedgerAccount();
        var owner = ledgerAccount.getOwnerAccount();
        return new LedgerEntryResponse(
                entry.getId(),
                entry.getTransaction().getId(),
                ledgerAccount.getId(),
                ledgerAccount.getAccountName(),
                ledgerAccount.getAccountType(),
                owner != null ? owner.getId() : null,
                owner != null ? owner.getAccountNumber() : null,
                entry.getEntrySide(),
                entry.getAmountMinor(),
                entry.getCurrency() != null ? entry.getCurrency() : ledgerAccount.getCurrency(),
                entry.getCreatedAt(),
                entry.getPostedAt()
        );
    }
}
