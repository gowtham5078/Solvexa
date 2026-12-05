package com.veriledger.transaction.dto;

import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;

import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        TransactionType transactionType,
        TransactionStatus status,
        long amountMinor,
        String currency,
        String idempotencyKey,
        UUID initiatedByUserId,
        UUID sourceAccountId,
        String sourceAccountNumber,
        UUID destinationAccountId,
        String destinationAccountNumber,
        boolean idempotentReplay,
        Instant createdAt
) {
}
