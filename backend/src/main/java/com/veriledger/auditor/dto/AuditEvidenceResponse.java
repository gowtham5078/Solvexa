package com.veriledger.auditor.dto;

import com.veriledger.auditor.entity.AuditEvidence;
import com.veriledger.auditor.entity.EvidenceType;

import java.time.Instant;
import java.util.UUID;

public record AuditEvidenceResponse(
        UUID id,
        UUID snapshotId,
        UUID reviewId,
        EvidenceType evidenceType,
        String evidenceReference,
        String contentDigest,
        String summary,
        UUID submittedBy,
        Instant createdAt
) {
    public static AuditEvidenceResponse from(AuditEvidence e) {
        return new AuditEvidenceResponse(
                e.getId(),
                e.getSnapshotId(),
                e.getReviewId(),
                e.getEvidenceType(),
                e.getEvidenceReference(),
                e.getContentDigest(),
                e.getSummary(),
                e.getSubmittedBy(),
                e.getCreatedAt()
        );
    }
}
