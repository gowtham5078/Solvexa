package com.veriledger.auditor.dto;

import com.veriledger.auditor.entity.AuditReview;
import com.veriledger.auditor.entity.ReviewDecision;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;

import java.time.Instant;
import java.util.UUID;

public record AuditReviewResponse(
        UUID id,
        UUID assignmentId,
        UUID snapshotId,
        UUID auditorId,
        ReviewDecision decision,
        String findings,
        SnapshotReviewStatus snapshotReviewStatus,
        Instant reviewedAt
) {
    public static AuditReviewResponse from(AuditReview r, SnapshotReviewStatus reviewStatus) {
        return new AuditReviewResponse(
                r.getId(),
                r.getAssignmentId(),
                r.getSnapshotId(),
                r.getAuditorId(),
                r.getDecision(),
                r.getFindings(),
                reviewStatus,
                r.getReviewedAt()
        );
    }
}
