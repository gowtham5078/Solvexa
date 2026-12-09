package com.veriledger.ledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReversalRequest(
        @NotNull(message = "Original transaction ID is required")
        UUID originalTransactionId,

        @NotBlank(message = "Reversal reason is required")
        @Size(max = 200, message = "Reason must not exceed 200 characters")
        String reason,

        @Positive(message = "Corrected amount must be greater than zero")
        Long correctedAmountMinor,

        @Size(max = 128, message = "Idempotency key must not exceed 128 characters")
        String idempotencyKey
) {
}
