package com.veriledger.merkle.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.util.UUID;

@Entity
@Immutable
@Table(name = "merkle_nodes")
public class MerkleNode implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tree_id", nullable = false, updatable = false)
    private UUID treeId;

    @Column(name = "node_level", nullable = false, updatable = false)
    private int nodeLevel;

    @Column(name = "node_index", nullable = false, updatable = false)
    private int nodeIndex;

    @Column(name = "node_hash", nullable = false, updatable = false, length = 64)
    private String nodeHash;

    @Column(name = "node_sum_minor", nullable = false, updatable = false)
    private long nodeSumMinor;

    @Column(name = "left_child_id", updatable = false)
    private UUID leftChildId;

    @Column(name = "right_child_id", updatable = false)
    private UUID rightChildId;

    @Transient
    private boolean newEntity = true;

    protected MerkleNode() {
    }

    public MerkleNode(
            UUID id,
            UUID treeId,
            int nodeLevel,
            int nodeIndex,
            String nodeHash,
            long nodeSumMinor,
            UUID leftChildId,
            UUID rightChildId) {
        this.id = id;
        this.treeId = treeId;
        this.nodeLevel = nodeLevel;
        this.nodeIndex = nodeIndex;
        this.nodeHash = nodeHash;
        this.nodeSumMinor = nodeSumMinor;
        this.leftChildId = leftChildId;
        this.rightChildId = rightChildId;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.newEntity = false;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PreUpdate
    @PreRemove
    void rejectMutation() {
        throw new IllegalStateException("Merkle nodes are immutable");
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getTreeId() {
        return treeId;
    }

    public int getNodeLevel() {
        return nodeLevel;
    }

    public int getNodeIndex() {
        return nodeIndex;
    }

    public String getNodeHash() {
        return nodeHash;
    }

    public long getNodeSumMinor() {
        return nodeSumMinor;
    }

    public UUID getLeftChildId() {
        return leftChildId;
    }

    public UUID getRightChildId() {
        return rightChildId;
    }
}
