package com.veriledger.attestation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record RegisterBankKeyRequest(
        @NotBlank(message = "Institution name is required")
        @Size(max = 120)
        String institution,

        @NotBlank(message = "Key ID is required")
        @Size(max = 64)
        String keyId,

        @NotBlank(message = "Public key (Base64 X.509 SPKI Ed25519) is required")
        String publicKeyBase64,

        @NotNull(message = "validFrom is required")
        Instant validFrom,

        @NotNull(message = "validUntil is required")
        Instant validUntil
) {
}
