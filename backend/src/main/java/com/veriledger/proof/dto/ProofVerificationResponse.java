package com.veriledger.proof.dto;

import com.veriledger.proof.entity.VerificationOutcome;

import java.time.Instant;
import java.util.UUID;

public record ProofVerificationResponse(
        UUID verificationId,
        UUID proofId,
        UUID snapshotId,
        String circuitVersion,
        String vkeyVersion,
        VerificationOutcome outcome,
        boolean cryptographicallyValid,
        boolean solvent,
        String details,
        UUID verifiedBy,
        Instant verifiedAt
) {
}
