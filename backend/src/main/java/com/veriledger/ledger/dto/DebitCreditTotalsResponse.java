package com.veriledger.ledger.dto;

import java.time.Instant;

public record DebitCreditTotalsResponse(
        String currency,
        long totalDebitsMinor,
        long totalCreditsMinor,
        boolean balanced,
        Instant calculatedAt
) {
}
