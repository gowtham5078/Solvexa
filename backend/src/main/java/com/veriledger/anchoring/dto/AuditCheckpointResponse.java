package com.veriledger.anchoring.dto;

import com.veriledger.anchoring.entity.AnchorStatus;
import com.veriledger.anchoring.entity.AuditCheckpoint;

import java.time.Instant;
import java.util.UUID;

public record AuditCheckpointResponse(
        UUID id,
        String checkpointCode,
        long latestSequence,
        UUID latestEventId,
        String auditChainHash,
        String externalStoreRef,
        String receiptDigest,
        AnchorStatus status,
        Instant anchoredAt
) {
    public static AuditCheckpointResponse from(AuditCheckpoint cp) {
        return new AuditCheckpointResponse(
                cp.getId(),
                cp.getCheckpointCode(),
                cp.getLatestSequence(),
                cp.getLatestEventId(),
                cp.getAuditChainHash(),
                cp.getExternalStoreRef(),
                cp.getReceiptDigest(),
                cp.getStatus(),
                cp.getAnchoredAt()
        );
    }
}
