package com.veriledger.proof.entity;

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
@Table(name = "proof_verifications")
public class ProofVerification {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "proof_id", updatable = false)
    private UUID proofId;

    @Column(name = "snapshot_id", updatable = false)
    private UUID snapshotId;

    @Column(name = "circuit_version", nullable = false, updatable = false, length = 64)
    private String circuitVersion;

    @Column(name = "vkey_version", nullable = false, updatable = false, length = 64)
    private String vkeyVersion;

    @Column(name = "vkey_sha256", updatable = false, length = 64)
    private String vkeySha256;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, length = 32)
    private VerificationOutcome outcome;

    @Column(name = "cryptographically_valid", nullable = false, updatable = false)
    private boolean cryptographicallyValid;

    @Column(name = "solvent", nullable = false, updatable = false)
    private boolean solvent;

    @Column(name = "details", nullable = false, updatable = false, length = 500)
    private String details;

    @Column(name = "verified_by", nullable = false, updatable = false)
    private UUID verifiedBy;

    @Column(name = "verified_at", nullable = false, updatable = false)
    private Instant verifiedAt;

    protected ProofVerification() {
    }

    public ProofVerification(
            UUID id,
            UUID proofId,
            UUID snapshotId,
            String circuitVersion,
            String vkeyVersion,
            VerificationOutcome outcome,
            boolean cryptographicallyValid,
            boolean solvent,
            String details,
            UUID verifiedBy) {
        this.id = id;
        this.proofId = proofId;
        this.snapshotId = snapshotId;
        this.circuitVersion = circuitVersion;
        this.vkeyVersion = vkeyVersion;
        this.outcome = outcome;
        this.cryptographicallyValid = cryptographicallyValid;
        this.solvent = solvent;
        this.details = details;
        this.verifiedBy = verifiedBy;
    }

    @PrePersist
    void onCreate() {
        if (this.verifiedAt == null) {
            this.verifiedAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getProofId() {
        return proofId;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public String getCircuitVersion() {
        return circuitVersion;
    }

    public String getVkeyVersion() {
        return vkeyVersion;
    }

    public String getVkeySha256() {
        return vkeySha256;
    }

    public void pinVkeySha256(String vkeySha256) {
        if (this.vkeySha256 == null) {
            this.vkeySha256 = vkeySha256;
        }
    }

    public VerificationOutcome getOutcome() {
        return outcome;
    }

    public boolean isCryptographicallyValid() {
        return cryptographicallyValid;
    }

    public boolean isSolvent() {
        return solvent;
    }

    public String getDetails() {
        return details;
    }

    public UUID getVerifiedBy() {
        return verifiedBy;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }
}
