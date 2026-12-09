package com.veriledger.merkle.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "merkle_trees")
public class MerkleTree {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "snapshot_id", nullable = false, unique = true, updatable = false)
    private UUID snapshotId;

    @Column(name = "root_hash", nullable = false, updatable = false, length = 64)
    private String rootHash;

    @Column(name = "root_sum_minor", nullable = false, updatable = false)
    private long rootSumMinor;

    @Column(name = "leaf_count", nullable = false, updatable = false)
    private int leafCount;

    @Column(name = "customer_count", nullable = false, updatable = false)
    private int customerCount;

    @Column(name = "tree_depth", nullable = false, updatable = false)
    private int treeDepth;

    @Column(name = "hash_algorithm", nullable = false, updatable = false, length = 48)
    private String hashAlgorithm;

    @Column(name = "anchor_match")
    private Boolean anchorMatch;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MerkleTree() {
    }

    public MerkleTree(
            UUID id,
            UUID snapshotId,
            String rootHash,
            long rootSumMinor,
            int leafCount,
            int customerCount,
            int treeDepth,
            String hashAlgorithm,
            UUID createdBy) {
        this.id = id;
        this.snapshotId = snapshotId;
        this.rootHash = rootHash;
        this.rootSumMinor = rootSumMinor;
        this.leafCount = leafCount;
        this.customerCount = customerCount;
        this.treeDepth = treeDepth;
        this.hashAlgorithm = hashAlgorithm;
        this.createdBy = createdBy;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public void recordAnchorMatch(boolean matched) {
        this.anchorMatch = matched;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public String getRootHash() {
        return rootHash;
    }

    public long getRootSumMinor() {
        return rootSumMinor;
    }

    public int getLeafCount() {
        return leafCount;
    }

    public int getCustomerCount() {
        return customerCount;
    }

    public int getTreeDepth() {
        return treeDepth;
    }

    public String getHashAlgorithm() {
        return hashAlgorithm;
    }

    public Boolean getAnchorMatch() {
        return anchorMatch;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
