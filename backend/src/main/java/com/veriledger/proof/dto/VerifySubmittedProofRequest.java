package com.veriledger.proof.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record VerifySubmittedProofRequest(
        @NotNull(message = "Snapshot ID is required")
        UUID snapshotId,

        @NotBlank(message = "Circuit version is required")
        String circuitVersion,

        @NotBlank(message = "Verification key version is required")
        String vkeyVersion,

        @NotBlank(message = "Proof JSON is required")
        String proofJson,

        @NotNull(message = "Public signals list is required")
        List<String> publicSignals,

        String vkeySha256
) {
    public VerifySubmittedProofRequest(
            UUID snapshotId,
            String circuitVersion,
            String vkeyVersion,
            String proofJson,
            List<String> publicSignals) {
        this(snapshotId, circuitVersion, vkeyVersion, proofJson, publicSignals, null);
    }
}
