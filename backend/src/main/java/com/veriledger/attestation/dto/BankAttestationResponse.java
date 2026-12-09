package com.veriledger.attestation.dto;

import com.veriledger.attestation.entity.AttestationStatus;
import com.veriledger.attestation.entity.BankAttestation;

import java.time.Instant;
import java.util.UUID;

public record BankAttestationResponse(
        UUID id,
        String institution,
        UUID snapshotId,
        long assetAmountMinor,
        String currency,
        boolean available,
        String accountScope,
        Instant issuedAt,
        Instant expiresAt,
        String keyId,
        String attestationDigest,
        AttestationStatus status,
        String rejectionReason,
        Instant verifiedAt
) {
    public static BankAttestationResponse from(BankAttestation a) {
        return new BankAttestationResponse(
                a.getId(),
                a.getInstitution(),
                a.getSnapshotId(),
                a.getAssetAmountMinor(),
                a.getCurrency(),
                a.isAvailable(),
                a.getAccountScope(),
                a.getIssuedAt(),
                a.getExpiresAt(),
                a.getKeyId(),
                a.getAttestationDigest(),
                a.getStatus(),
                a.getRejectionReason(),
                a.getVerifiedAt()
        );
    }
}
