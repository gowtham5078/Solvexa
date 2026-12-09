package com.veriledger.snapshot.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "financial_snapshots")
public class FinancialSnapshot {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "cutoff_time", nullable = false, updatable = false)
    private Instant cutoffTime;

    @Column(name = "ledger_watermark", nullable = false, updatable = false)
    private long ledgerWatermark;

    @Column(name = "account_count", nullable = false)
    private int accountCount;

    @Column(name = "total_liabilities_minor", nullable = false)
    private long totalLiabilitiesMinor;

    @Column(name = "total_bank_assets_minor", nullable = false)
    private long totalBankAssetsMinor;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 20)
    private SnapshotStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 32)
    private SnapshotReviewStatus reviewStatus;

    @Column(name = "approved_review_id")
    private UUID approvedReviewId;

    @Column(name = "reconciliation_passed", nullable = false, updatable = false)
    private boolean reconciliationPassed;

    @Column(name = "supersedes_snapshot_id", updatable = false)
    private UUID supersedesSnapshotId;

    @Column(name = "creation_reason", nullable = false, updatable = false, length = 255)
    private String creationReason;

    @Column(name = "population_evidence", nullable = false, columnDefinition = "TEXT")
    private String populationEvidence;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FinancialSnapshot() {
    }

    public FinancialSnapshot(
            UUID id,
            String currency,
            Instant cutoffTime,
            long ledgerWatermark,
            int accountCount,
            long totalLiabilitiesMinor,
            long totalBankAssetsMinor,
            SnapshotStatus status,
            boolean reconciliationPassed,
            UUID supersedesSnapshotId,
            String creationReason,
            String populationEvidence,
            UUID createdBy) {
        this.id = id;
        this.currency = currency;
        this.cutoffTime = cutoffTime;
        this.ledgerWatermark = ledgerWatermark;
        this.accountCount = accountCount;
        this.totalLiabilitiesMinor = totalLiabilitiesMinor;
        this.totalBankAssetsMinor = totalBankAssetsMinor;
        this.status = status;
        this.reviewStatus = (status == SnapshotStatus.COMPLETED && reconciliationPassed)
                ? SnapshotReviewStatus.RECONCILED
                : SnapshotReviewStatus.CREATED;
        this.reconciliationPassed = reconciliationPassed;
        this.supersedesSnapshotId = supersedesSnapshotId;
        this.creationReason = creationReason;
        this.populationEvidence = populationEvidence;
        this.createdBy = createdBy;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    @PreRemove
    void rejectDeletion() {
        throw new IllegalStateException("Financial snapshots cannot be deleted");
    }

    public void markUnderExternalReview() {
        if (this.reviewStatus != SnapshotReviewStatus.RECONCILED) {
            throw new IllegalStateException("Only RECONCILED snapshots can enter external review");
        }
        this.reviewStatus = SnapshotReviewStatus.UNDER_EXTERNAL_REVIEW;
    }

    public void recordAuditDecision(boolean approved, UUID reviewId) {
        if (this.reviewStatus != SnapshotReviewStatus.UNDER_EXTERNAL_REVIEW) {
            throw new IllegalStateException("Snapshot must be UNDER_EXTERNAL_REVIEW to record audit decision");
        }
        if (approved) {
            this.reviewStatus = SnapshotReviewStatus.APPROVED;
            this.approvedReviewId = reviewId;
        } else {
            this.reviewStatus = SnapshotReviewStatus.REJECTED;
            this.approvedReviewId = null;
        }
    }

    public void markEligibleForProof() {
        if (this.reviewStatus != SnapshotReviewStatus.APPROVED) {
            throw new IllegalStateException("Only APPROVED snapshots can become ELIGIBLE_FOR_PROOF");
        }
        this.reviewStatus = SnapshotReviewStatus.ELIGIBLE_FOR_PROOF;
    }

    public UUID getId() {
        return id;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCutoffTime() {
        return cutoffTime;
    }

    public long getLedgerWatermark() {
        return ledgerWatermark;
    }

    public int getAccountCount() {
        return accountCount;
    }

    public long getTotalLiabilitiesMinor() {
        return totalLiabilitiesMinor;
    }

    public long getTotalBankAssetsMinor() {
        return totalBankAssetsMinor;
    }

    public SnapshotStatus getStatus() {
        return status;
    }

    public SnapshotReviewStatus getReviewStatus() {
        return reviewStatus;
    }

    public UUID getApprovedReviewId() {
        return approvedReviewId;
    }

    public boolean isReconciliationPassed() {
        return reconciliationPassed;
    }

    public UUID getSupersedesSnapshotId() {
        return supersedesSnapshotId;
    }

    public String getCreationReason() {
        return creationReason;
    }

    public String getPopulationEvidence() {
        return populationEvidence;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
