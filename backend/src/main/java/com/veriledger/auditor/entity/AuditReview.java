package com.veriledger.auditor.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "audit_reviews")
public class AuditReview {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "assignment_id", nullable = false, unique = true, updatable = false)
    private UUID assignmentId;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Column(name = "auditor_id", nullable = false, updatable = false)
    private UUID auditorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, updatable = false, length = 20)
    private ReviewDecision decision;

    @Column(name = "findings", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String findings;

    @Column(name = "reviewed_at", nullable = false, updatable = false)
    private Instant reviewedAt;

    protected AuditReview() {
    }

    public AuditReview(
            UUID id,
            UUID assignmentId,
            UUID snapshotId,
            UUID auditorId,
            ReviewDecision decision,
            String findings) {
        this.id = id;
        this.assignmentId = assignmentId;
        this.snapshotId = snapshotId;
        this.auditorId = auditorId;
        this.decision = decision;
        this.findings = findings;
    }

    @PrePersist
    void onCreate() {
        if (this.reviewedAt == null) {
            this.reviewedAt = Instant.now();
        }
    }

    @PreUpdate
    @PreRemove
    void rejectMutation() {
        throw new IllegalStateException("Audit reviews are immutable and cannot be modified or deleted");
    }

    public UUID getId() {
        return id;
    }

    public UUID getAssignmentId() {
        return assignmentId;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public UUID getAuditorId() {
        return auditorId;
    }

    public ReviewDecision getDecision() {
        return decision;
    }

    public String getFindings() {
        return findings;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }
}
