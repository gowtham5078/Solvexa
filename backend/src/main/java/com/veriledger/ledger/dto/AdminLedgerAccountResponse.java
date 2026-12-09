package com.veriledger.ledger.dto;

import com.veriledger.ledger.entity.LedgerAccountStatus;
import com.veriledger.ledger.entity.LedgerAccountType;

import java.time.Instant;
import java.util.UUID;

public record AdminLedgerAccountResponse(
        UUID id,
        String accountName,
        LedgerAccountType accountType,
        UUID ownerAccountId,
        String ownerAccountNumber,
        String ownerName,
        String currency,
        LedgerAccountStatus status,
        long totalDebitsMinor,
        long totalCreditsMinor,
        long balanceMinor,
        Instant createdAt
) {
}
