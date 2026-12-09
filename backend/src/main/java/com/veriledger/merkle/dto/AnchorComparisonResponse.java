package com.veriledger.merkle.dto;

import java.time.Instant;
import java.util.UUID;

public record AnchorComparisonResponse(
        boolean valid,
        UUID snapshotId,
        UUID treeId,
        String recomputedRootHash,
        long recomputedRootSumMinor,
        long snapshotLiabilitiesMinor,
        String message,
        Instant comparedAt
) {
}
