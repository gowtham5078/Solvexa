package com.veriledger.attestation.dto;

import com.veriledger.attestation.entity.BankKeyStatus;
import com.veriledger.attestation.entity.BankTrustedKey;

import java.time.Instant;
import java.util.UUID;

public record BankTrustedKeyResponse(
        UUID id,
        String institution,
        String keyId,
        String publicKeyBase64,
        String algorithm,
        BankKeyStatus status,
        Instant validFrom,
        Instant validUntil,
        boolean revoked,
        Instant revokedAt,
        String revocationReason,
        String replacementKeyId,
        Instant lastUsedAt,
        Instant createdAt
) {
    public static BankTrustedKeyResponse from(BankTrustedKey k) {
        return new BankTrustedKeyResponse(
                k.getId(),
                k.getInstitution(),
                k.getKeyId(),
                k.getPublicKeyBase64(),
                k.getAlgorithm(),
                k.effectiveStatusAt(Instant.now()),
                k.getValidFrom(),
                k.getValidUntil(),
                k.isRevoked(),
                k.getRevokedAt(),
                k.getRevocationReason(),
                k.getReplacementKeyId(),
                k.getLastUsedAt(),
                k.getCreatedAt()
        );
    }
}
