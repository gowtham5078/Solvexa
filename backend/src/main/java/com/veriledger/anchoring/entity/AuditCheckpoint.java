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
@Table(name = "audit_checkpoints")
public class AuditCheckpoint {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "checkpoint_code", nullable = false, unique = true, updatable = false, length = 64)
    private String checkpointCode;

    @Column(name = "latest_sequence", nullable = false, updatable = false)
    private long latestSequence;

    @Column(name = "latest_event_id", updatable = false)
    private UUID latestEventId;

    @Column(name = "audit_chain_hash", nullable = false, updatable = false, length = 64)
    private String auditChainHash;

    @Column(name = "external_store_ref", nullable = false, updatable = false, length = 255)
    private String externalStoreRef;

    @Column(name = "receipt_digest", nullable = false, updatable = false, length = 64)
    private String receiptDigest;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AnchorStatus status;

    @Column(name = "anchored_at", nullable = false, updatable = false)
    private Instant anchoredAt;

    protected AuditCheckpoint() {
    }

    public AuditCheckpoint(
            UUID id,
            String checkpointCode,
            long latestSequence,
            UUID latestEventId,
            String auditChainHash,
            String externalStoreRef,
            String receiptDigest,
            Instant anchoredAt) {
        this.id = id;
        this.checkpointCode = checkpointCode;
        this.latestSequence = latestSequence;
        this.latestEventId = latestEventId;
        this.auditChainHash = auditChainHash;
        this.externalStoreRef = externalStoreRef;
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

    public String getCheckpointCode() {
        return checkpointCode;
    }

    public long getLatestSequence() {
        return latestSequence;
    }

    public UUID getLatestEventId() {
        return latestEventId;
    }

    public String getAuditChainHash() {
        return auditChainHash;
    }

    public String getExternalStoreRef() {
        return externalStoreRef;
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
