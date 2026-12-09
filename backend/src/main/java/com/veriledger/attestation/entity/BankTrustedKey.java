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
@Table(name = "bank_trusted_keys")
public class BankTrustedKey {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "institution", nullable = false, updatable = false, length = 120)
    private String institution;

    @Column(name = "key_id", nullable = false, unique = true, updatable = false, length = 64)
    private String keyId;

    @Column(name = "public_key_base64", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String publicKeyBase64;

    @Column(name = "algorithm", nullable = false, updatable = false, length = 32)
    private String algorithm = "Ed25519";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private BankKeyStatus status = BankKeyStatus.ACTIVE;

    @Column(name = "valid_from", nullable = false, updatable = false)
    private Instant validFrom;

    @Column(name = "valid_until", nullable = false, updatable = false)
    private Instant validUntil;

    @Column(name = "revoked", nullable = false)
    private boolean revoked;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revocation_reason", length = 255)
    private String revocationReason;

    @Column(name = "replacement_key_id", length = 64)
    private String replacementKeyId;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BankTrustedKey() {
    }

    public BankTrustedKey(
            UUID id,
            String institution,
            String keyId,
            String publicKeyBase64,
            Instant validFrom,
            Instant validUntil,
            UUID createdBy) {
        this.id = id;
        this.institution = institution;
        this.keyId = keyId;
        this.publicKeyBase64 = publicKeyBase64;
        this.validFrom = validFrom;
        this.validUntil = validUntil;
        this.revoked = false;
        this.algorithm = "Ed25519";
        this.status = validFrom.isAfter(Instant.now()) ? BankKeyStatus.PENDING : BankKeyStatus.ACTIVE;
        this.createdBy = createdBy;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
        if (this.algorithm == null) {
            this.algorithm = "Ed25519";
        }
        if (this.status == null) {
            this.status = this.revoked ? BankKeyStatus.REVOKED : BankKeyStatus.ACTIVE;
        }
    }

    public void revoke(String reason) {
        this.revoked = true;
        this.status = BankKeyStatus.REVOKED;
        this.revokedAt = Instant.now();
        this.revocationReason = reason;
    }

    public void markCompromised(String reason) {
        this.revoked = true;
        this.status = BankKeyStatus.COMPROMISED;
        this.revokedAt = Instant.now();
        this.revocationReason = reason;
    }

    public void markSuperseded(String replacementKeyId, String reason) {
        this.status = BankKeyStatus.SUPERSEDED;
        this.replacementKeyId = replacementKeyId;
        this.revocationReason = reason;
    }

    public void recordUsage(Instant usedAt) {
        this.lastUsedAt = usedAt;
    }

    public BankKeyStatus effectiveStatusAt(Instant at) {
        if (this.status == BankKeyStatus.COMPROMISED || this.status == BankKeyStatus.REVOKED || this.revoked) {
            return this.status == BankKeyStatus.COMPROMISED ? BankKeyStatus.COMPROMISED : BankKeyStatus.REVOKED;
        }
        if (this.status == BankKeyStatus.SUPERSEDED) {
            return BankKeyStatus.SUPERSEDED;
        }
        if (at.isBefore(this.validFrom)) {
            return BankKeyStatus.PENDING;
        }
        if (at.isAfter(this.validUntil)) {
            return BankKeyStatus.EXPIRED;
        }
        return BankKeyStatus.ACTIVE;
    }

    public UUID getId() {
        return id;
    }

    public String getInstitution() {
        return institution;
    }

    public String getKeyId() {
        return keyId;
    }

    public String getPublicKeyBase64() {
        return publicKeyBase64;
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public BankKeyStatus getStatus() {
        return status;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public String getReplacementKeyId() {
        return replacementKeyId;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
