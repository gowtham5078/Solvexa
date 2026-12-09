package com.veriledger.attestation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record RotateBankKeyRequest(
        @NotBlank(message = "Replacement key ID is required")
        @Size(max = 64)
        String newKeyId,

        @NotBlank(message = "Replacement Ed25519 SPKI public key (Base64) is required")
        String publicKeyBase64,

        @NotNull(message = "validFrom is required")
        Instant validFrom,

        @NotNull(message = "validUntil is required")
        Instant validUntil,

        @Size(max = 255)
        String reason
) {
}
