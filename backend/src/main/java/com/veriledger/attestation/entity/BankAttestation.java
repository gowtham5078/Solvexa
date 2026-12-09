package com.veriledger.attestation.entity;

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
@Table(name = "bank_attestations")
public class BankAttestation {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "institution", nullable = false, updatable = false, length = 120)
    private String institution;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Column(name = "asset_amount_minor", nullable = false, updatable = false)
    private long assetAmountMinor;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "available", nullable = false, updatable = false)
    private boolean available;

    @Column(name = "account_scope", nullable = false, updatable = false, length = 120)
    private String accountScope;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "key_id", nullable = false, updatable = false, length = 64)
    private String keyId;

    @Column(name = "attestation_digest", nullable = false, updatable = false, length = 64)
    private String attestationDigest;

    @Column(name = "signature", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String signature;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private AttestationStatus status;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "submitted_by", nullable = false, updatable = false)
    private UUID submittedBy;

    @Column(name = "verified_at", nullable = false, updatable = false)
    private Instant verifiedAt;

    protected BankAttestation() {
    }

    public BankAttestation(
            UUID id,
            String institution,
            UUID snapshotId,
            long assetAmountMinor,
            String currency,
            boolean available,
            String accountScope,
            Instant issuedAt,
            Instant expiresAt,
            String keyId,
            String attestationDigest,
            String signature,
            AttestationStatus status,
            String rejectionReason,
            UUID submittedBy) {
        this.id = id;
        this.institution = institution;
        this.snapshotId = snapshotId;
        this.assetAmountMinor = assetAmountMinor;
        this.currency = currency;
        this.available = available;
        this.accountScope = accountScope;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.keyId = keyId;
        this.attestationDigest = attestationDigest;
        this.signature = signature;
        this.status = status;
        this.rejectionReason = rejectionReason;
        this.submittedBy = submittedBy;
    }

    @PrePersist
    void onCreate() {
        if (this.verifiedAt == null) {
            this.verifiedAt = Instant.now();
        }
    }

    public void supersede() {
        if (this.status == AttestationStatus.ACCEPTED) {
            this.status = AttestationStatus.SUPERSEDED;
        }
    }

    public void revoke(String reason) {
        this.status = AttestationStatus.REVOKED;
        this.rejectionReason = reason;
    }

    public UUID getId() {
        return id;
    }

    public String getInstitution() {
        return institution;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public long getAssetAmountMinor() {
        return assetAmountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public boolean isAvailable() {
        return available;
    }

    public String getAccountScope() {
        return accountScope;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public String getKeyId() {
        return keyId;
    }

    public String getAttestationDigest() {
        return attestationDigest;
    }

    public String getSignature() {
        return signature;
    }

    public AttestationStatus getStatus() {
        return status;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public UUID getSubmittedBy() {
        return submittedBy;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }
}
