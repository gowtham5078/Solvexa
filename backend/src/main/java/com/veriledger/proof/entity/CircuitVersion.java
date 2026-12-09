package com.veriledger.proof.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "circuit_versions")
public class CircuitVersion {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "circuit_version", nullable = false, updatable = false, length = 64)
    private String circuitVersion;

    @Column(name = "vkey_version", nullable = false, updatable = false, length = 64)
    private String vkeyVersion;

    @Column(name = "proof_protocol", nullable = false, updatable = false, length = 32)
    private String proofProtocol;

    @Column(name = "public_input_schema_version", nullable = false, updatable = false, length = 32)
    private String publicInputSchemaVersion;

    @Column(name = "tree_depth", nullable = false, updatable = false)
    private int treeDepth;

    @Column(name = "max_leaves", nullable = false, updatable = false)
    private int maxLeaves;

    @Column(name = "vkey_sha256", nullable = false, length = 64)
    private String vkeySha256;

    @Column(name = "verification_key_json", nullable = false, columnDefinition = "TEXT")
    private String verificationKeyJson;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CircuitVersion() {
    }

    public CircuitVersion(
            UUID id,
            String circuitVersion,
            String vkeyVersion,
            String proofProtocol,
            String publicInputSchemaVersion,
            int treeDepth,
            int maxLeaves,
            String vkeySha256,
            String verificationKeyJson,
            boolean active) {
        this.id = id;
        this.circuitVersion = circuitVersion;
        this.vkeyVersion = vkeyVersion;
        this.proofProtocol = proofProtocol;
        this.publicInputSchemaVersion = publicInputSchemaVersion;
        this.treeDepth = treeDepth;
        this.maxLeaves = maxLeaves;
        this.vkeySha256 = vkeySha256;
        this.verificationKeyJson = verificationKeyJson;
        this.active = active;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public void updateVerificationKey(String vkeySha256, String verificationKeyJson) {
        this.vkeySha256 = vkeySha256;
        this.verificationKeyJson = verificationKeyJson;
    }

    public UUID getId() {
        return id;
    }

    public String getCircuitVersion() {
        return circuitVersion;
    }

    public String getVkeyVersion() {
        return vkeyVersion;
    }

    public String getProofProtocol() {
        return proofProtocol;
    }

    public String getPublicInputSchemaVersion() {
        return publicInputSchemaVersion;
    }

    public int getTreeDepth() {
        return treeDepth;
    }

    public int getMaxLeaves() {
        return maxLeaves;
    }

    public String getVkeySha256() {
        return vkeySha256;
    }

    public String getVerificationKeyJson() {
        return verificationKeyJson;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
