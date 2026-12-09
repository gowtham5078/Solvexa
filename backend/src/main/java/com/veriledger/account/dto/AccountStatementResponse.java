package com.veriledger.account.dto;

import com.veriledger.ledger.dto.LedgerEntryResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AccountStatementResponse(
        UUID accountId,
        String accountNumber,
        String currency,
        Instant from,
        Instant to,
        long openingBalanceMinor,
        long closingBalanceMinor,
        long totalCreditsMinor,
        long totalDebitsMinor,
        int entryCount,
        List<LedgerEntryResponse> entries
) {
}
