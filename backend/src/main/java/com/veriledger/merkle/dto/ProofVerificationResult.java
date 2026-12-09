package com.veriledger.merkle.dto;

public record ProofVerificationResult(
        boolean valid,
        String computedRootHash,
        long computedRootSumMinor,
        String message
) {
}
