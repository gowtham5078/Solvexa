package com.veriledger.anchoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record AnchorMerkleRootRequest(
        @NotNull(message = "Snapshot ID is required")
        UUID snapshotId,

        @NotBlank(message = "Merkle root is required")
        @Pattern(regexp = "^[0-9a-fA-F]{64}$", message = "Merkle root must be a 64-character hex digest")
        String merkleRoot,

        @Size(max = 48, message = "Hash algorithm must not exceed 48 characters")
        String hashAlgorithm
) {
}
