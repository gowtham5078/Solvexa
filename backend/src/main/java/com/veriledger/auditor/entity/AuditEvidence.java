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
@Table(name = "audit_evidence")
public class AuditEvidence {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Column(name = "review_id", updatable = false)
    private UUID reviewId;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_type", nullable = false, updatable = false, length = 48)
    private EvidenceType evidenceType;

    @Column(name = "evidence_reference", nullable = false, updatable = false, length = 255)
    private String evidenceReference;

    @Column(name = "content_digest", nullable = false, updatable = false, length = 64)
    private String contentDigest;

    @Column(name = "summary", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String summary;

    @Column(name = "submitted_by", nullable = false, updatable = false)
    private UUID submittedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditEvidence() {
    }

    public AuditEvidence(
            UUID id,
            UUID snapshotId,
            UUID reviewId,
            EvidenceType evidenceType,
            String evidenceReference,
            String contentDigest,
            String summary,
            UUID submittedBy) {
        this.id = id;
        this.snapshotId = snapshotId;
        this.reviewId = reviewId;
        this.evidenceType = evidenceType;
        this.evidenceReference = evidenceReference;
        this.contentDigest = contentDigest;
        this.summary = summary;
        this.submittedBy = submittedBy;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    @PreUpdate
    @PreRemove
    void rejectMutation() {
        throw new IllegalStateException("Audit evidence records are immutable and cannot be modified or deleted");
    }

    public UUID getId() {
        return id;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public UUID getReviewId() {
        return reviewId;
    }

    public EvidenceType getEvidenceType() {
        return evidenceType;
    }

    public String getEvidenceReference() {
        return evidenceReference;
    }

    public String getContentDigest() {
        return contentDigest;
    }

    public String getSummary() {
        return summary;
    }

    public UUID getSubmittedBy() {
        return submittedBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
