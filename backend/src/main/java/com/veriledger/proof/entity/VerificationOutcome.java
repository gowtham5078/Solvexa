package com.veriledger.proof.entity;

public enum VerificationOutcome {
    VERIFIED_SOLVENT,
    VERIFIED_NOT_SOLVENT,
    INVALID_PROOF,
    MISSING_ATTESTATION,
    STALE_SNAPSHOT
}
