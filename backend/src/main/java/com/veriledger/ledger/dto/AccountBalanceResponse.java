package com.veriledger.ledger.dto;

import java.time.Instant;
import java.util.UUID;

public record AccountBalanceResponse(
        UUID accountId,
        String accountNumber,
        UUID ledgerAccountId,
        String currency,
        long totalCreditsMinor,
        long totalDebitsMinor,
        long balanceMinor,
        Instant calculatedAt
) {
}
