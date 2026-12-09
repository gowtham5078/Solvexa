package com.veriledger.proof.dto;

import java.time.Instant;
import java.util.UUID;

public record ProofJobStatusResponse(
        UUID jobId,
        UUID snapshotId,
        UUID requestedBy,
        ProofJobStatus status,
        int progress,
        String message,
        UUID proofId,
        Instant createdAt,
        Instant updatedAt
) {
}
