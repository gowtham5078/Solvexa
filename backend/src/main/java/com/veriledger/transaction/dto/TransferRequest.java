package com.veriledger.transaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record TransferRequest(
        @NotNull(message = "Source account ID is required")
        UUID sourceAccountId,

        UUID destinationAccountId,

        String destinationAccountNumber,

        @NotNull(message = "Amount in minor units is required")
        @Positive(message = "Transfer amount must be positive")
        Long amountMinor,

        @NotBlank(message = "Currency is required")
        @Pattern(regexp = "^[A-Za-z]{3}$", message = "Currency must be a 3-letter ISO code")
        String currency,

        String idempotencyKey
) {
}
