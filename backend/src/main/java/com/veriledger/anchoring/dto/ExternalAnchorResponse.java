package com.veriledger.anchoring.dto;

import com.veriledger.anchoring.entity.AnchorStatus;
import com.veriledger.anchoring.entity.ExternalAnchor;

import java.time.Instant;
import java.util.UUID;

public record ExternalAnchorResponse(
        UUID id,
        UUID snapshotId,
        String anchorType,
        String merkleRoot,
        long totalLiabilitiesMinor,
        int accountCount,
        long ledgerWatermark,
        String hashAlgorithm,
        UUID approvalReference,
        String externalReceiptRef,
        String receiptDigest,
        AnchorStatus status,
        Instant anchoredAt
) {
    public static ExternalAnchorResponse from(ExternalAnchor anchor) {
        return new ExternalAnchorResponse(
                anchor.getId(),
                anchor.getSnapshotId(),
                anchor.getAnchorType(),
                anchor.getMerkleRoot(),
                anchor.getTotalLiabilitiesMinor(),
                anchor.getAccountCount(),
                anchor.getLedgerWatermark(),
                anchor.getHashAlgorithm(),
                anchor.getApprovalReference(),
                anchor.getExternalReceiptRef(),
                anchor.getReceiptDigest(),
                anchor.getStatus(),
                anchor.getAnchoredAt()
        );
    }
}
