package com.veriledger.anchoring.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "external_anchors")
public class ExternalAnchor {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Column(name = "anchor_type", nullable = false, updatable = false, length = 40)
    private String anchorType;

    @Column(name = "merkle_root", nullable = false, updatable = false, length = 64)
    private String merkleRoot;

    @Column(name = "total_liabilities_minor", nullable = false, updatable = false)
    private long totalLiabilitiesMinor;

    @Column(name = "account_count", nullable = false, updatable = false)
    private int accountCount;

    @Column(name = "ledger_watermark", nullable = false, updatable = false)
    private long ledgerWatermark;

    @Column(name = "hash_algorithm", nullable = false, updatable = false, length = 48)
    private String hashAlgorithm;

    @Column(name = "approval_reference", nullable = false, updatable = false)
    private UUID approvalReference;

    @Column(name = "external_receipt_ref", nullable = false, updatable = false, length = 255)
    private String externalReceiptRef;

    @Column(name = "receipt_digest", nullable = false, updatable = false, length = 64)
    private String receiptDigest;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AnchorStatus status;

    @Column(name = "anchored_at", nullable = false, updatable = false)
    private Instant anchoredAt;

    protected ExternalAnchor() {
    }

    public ExternalAnchor(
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
            Instant anchoredAt) {
        this.id = id;
        this.snapshotId = snapshotId;
        this.anchorType = anchorType;
        this.merkleRoot = merkleRoot;
        this.totalLiabilitiesMinor = totalLiabilitiesMinor;
        this.accountCount = accountCount;
        this.ledgerWatermark = ledgerWatermark;
        this.hashAlgorithm = hashAlgorithm;
        this.approvalReference = approvalReference;
        this.externalReceiptRef = externalReceiptRef;
        this.receiptDigest = receiptDigest;
        this.status = AnchorStatus.ANCHORED;
        this.anchoredAt = anchoredAt;
    }

    @PrePersist
    void onCreate() {
        if (this.anchoredAt == null) {
            this.anchoredAt = Instant.now();
        }
    }

    public void updateVerificationStatus(boolean valid) {
        this.status = valid ? AnchorStatus.VERIFIED : AnchorStatus.MISMATCH;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public String getAnchorType() {
        return anchorType;
    }

    public String getMerkleRoot() {
        return merkleRoot;
    }

    public long getTotalLiabilitiesMinor() {
        return totalLiabilitiesMinor;
    }

    public int getAccountCount() {
        return accountCount;
    }

    public long getLedgerWatermark() {
        return ledgerWatermark;
    }

    public String getHashAlgorithm() {
        return hashAlgorithm;
    }

    public UUID getApprovalReference() {
        return approvalReference;
    }

    public String getExternalReceiptRef() {
        return externalReceiptRef;
    }

    public String getReceiptDigest() {
        return receiptDigest;
    }

    public AnchorStatus getStatus() {
        return status;
    }

    public Instant getAnchoredAt() {
        return anchoredAt;
    }
}
