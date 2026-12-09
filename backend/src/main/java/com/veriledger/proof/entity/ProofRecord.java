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
@Table(name = "proof_records")
public class ProofRecord {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Column(name = "merkle_tree_id", nullable = false, updatable = false)
    private UUID merkleTreeId;

    @Column(name = "attestation_id", nullable = false, updatable = false)
    private UUID attestationId;

    @Column(name = "circuit_version", nullable = false, updatable = false, length = 64)
    private String circuitVersion;

    @Column(name = "vkey_version", nullable = false, updatable = false, length = 64)
    private String vkeyVersion;

    @Column(name = "vkey_sha256", updatable = false, length = 64)
    private String vkeySha256;

    @Column(name = "proof_protocol", nullable = false, updatable = false, length = 32)
    private String proofProtocol;

    @Column(name = "public_input_schema_version", nullable = false, updatable = false, length = 32)
    private String publicInputSchemaVersion;

    @Column(name = "merkle_root", nullable = false, updatable = false, length = 64)
    private String merkleRoot;

    @Column(name = "attestation_digest", nullable = false, updatable = false, length = 64)
    private String attestationDigest;

    @Column(name = "total_liabilities_minor", nullable = false, updatable = false)
    private long totalLiabilitiesMinor;

    @Column(name = "attested_assets_minor", nullable = false, updatable = false)
    private long attestedAssetsMinor;

    @Column(name = "solvent", nullable = false, updatable = false)
    private boolean solvent;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, updatable = false, length = 32)
    private ProofStatus status;

    @Column(name = "proof_json", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String proofJson;

    @Column(name = "public_inputs_json", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String publicInputsJson;

    @Column(name = "proof_hash", nullable = false, updatable = false, length = 64)
    private String proofHash;

    @Column(name = "generation_time_ms", nullable = false, updatable = false)
    private long generationTimeMs;

    @Column(name = "generated_by", nullable = false, updatable = false)
    private UUID generatedBy;

    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    protected ProofRecord() {
    }

    public ProofRecord(
            UUID id,
            UUID snapshotId,
            UUID merkleTreeId,
            UUID attestationId,
            String circuitVersion,
            String vkeyVersion,
            String proofProtocol,
            String publicInputSchemaVersion,
            String merkleRoot,
            String attestationDigest,
            long totalLiabilitiesMinor,
            long attestedAssetsMinor,
            boolean solvent,
            ProofStatus status,
            String proofJson,
            String publicInputsJson,
            String proofHash,
            long generationTimeMs,
            UUID generatedBy) {
        this.id = id;
        this.snapshotId = snapshotId;
        this.merkleTreeId = merkleTreeId;
        this.attestationId = attestationId;
        this.circuitVersion = circuitVersion;
        this.vkeyVersion = vkeyVersion;
        this.proofProtocol = proofProtocol;
        this.publicInputSchemaVersion = publicInputSchemaVersion;
        this.merkleRoot = merkleRoot;
        this.attestationDigest = attestationDigest;
        this.totalLiabilitiesMinor = totalLiabilitiesMinor;
        this.attestedAssetsMinor = attestedAssetsMinor;
        this.solvent = solvent;
        this.status = status;
        this.proofJson = proofJson;
        this.publicInputsJson = publicInputsJson;
        this.proofHash = proofHash;
        this.generationTimeMs = generationTimeMs;
        this.generatedBy = generatedBy;
    }

    @PrePersist
    void onCreate() {
        if (this.generatedAt == null) {
            this.generatedAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public UUID getMerkleTreeId() {
        return merkleTreeId;
    }

    public UUID getAttestationId() {
        return attestationId;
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

    public String getProofProtocol() {
        return proofProtocol;
    }

    public String getPublicInputSchemaVersion() {
        return publicInputSchemaVersion;
    }

    public String getMerkleRoot() {
        return merkleRoot;
    }

    public String getAttestationDigest() {
        return attestationDigest;
    }

    public long getTotalLiabilitiesMinor() {
        return totalLiabilitiesMinor;
    }

    public long getAttestedAssetsMinor() {
        return attestedAssetsMinor;
    }

    public boolean isSolvent() {
        return solvent;
    }

    public ProofStatus getStatus() {
        return status;
    }

    public String getProofJson() {
        return proofJson;
    }

    public String getPublicInputsJson() {
        return publicInputsJson;
    }

    public String getProofHash() {
        return proofHash;
    }

    public long getGenerationTimeMs() {
        return generationTimeMs;
    }

    public UUID getGeneratedBy() {
        return generatedBy;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }
}
