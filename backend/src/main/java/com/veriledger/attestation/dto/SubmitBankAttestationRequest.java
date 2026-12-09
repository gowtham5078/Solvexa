package com.veriledger.attestation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public record SubmitBankAttestationRequest(
        @NotBlank(message = "Institution is required")
        @Size(max = 120)
        String institution,

        @NotNull(message = "Snapshot ID is required")
        UUID snapshotId,

        @NotNull(message = "Asset amount is required")
        @PositiveOrZero(message = "Asset amount must be non-negative")
        Long assetAmountMinor,

        @NotBlank(message = "Currency is required")
        @Size(min = 3, max = 3)
        String currency,

        @NotNull(message = "Availability flag is required")
        Boolean available,

        @Size(max = 120)
        String accountScope,

        @NotNull(message = "issuedAt is required")
        Instant issuedAt,

        @NotNull(message = "expiresAt is required")
        Instant expiresAt,

        @NotBlank(message = "Key ID is required")
        @Size(max = 64)
        String keyId,

        @NotBlank(message = "Ed25519 signature (Base64) is required")
        String signature
) {
}
