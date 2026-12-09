package com.veriledger.auditor.dto;

import com.veriledger.auditor.entity.AssignmentStatus;
import com.veriledger.auditor.entity.AuditorAssignment;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;

import java.time.Instant;
import java.util.UUID;

public record AuditorAssignmentResponse(
        UUID id,
        UUID auditorId,
        UUID snapshotId,
        AssignmentStatus assignmentStatus,
        SnapshotReviewStatus snapshotReviewStatus,
        UUID assignedBy,
        Instant assignedAt
) {
    public static AuditorAssignmentResponse from(AuditorAssignment a, SnapshotReviewStatus reviewStatus) {
        return new AuditorAssignmentResponse(
                a.getId(),
                a.getAuditorId(),
                a.getSnapshotId(),
                a.getStatus(),
                reviewStatus,
                a.getAssignedBy(),
                a.getAssignedAt()
        );
    }
}
