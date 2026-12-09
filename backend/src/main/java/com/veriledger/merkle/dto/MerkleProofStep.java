package com.veriledger.merkle.dto;

public record MerkleProofStep(
        int level,
        int siblingIndex,
        boolean siblingOnLeft,
        String siblingHash,
        long siblingSumMinor
) {
}
