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
@Table(name = "merkle_leaves")
public class MerkleLeaf implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "tree_id", nullable = false, updatable = false)
    private UUID treeId;

    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    @Column(name = "account_id", updatable = false)
    private UUID accountId;

    @Column(name = "leaf_index", nullable = false, updatable = false)
    private int leafIndex;

    @Column(name = "balance_minor", nullable = false, updatable = false)
    private long balanceMinor;

    @Column(name = "salt_hex", nullable = false, updatable = false, length = 64)
    private String saltHex;

    @Column(name = "leaf_hash", nullable = false, updatable = false, length = 64)
    private String leafHash;

    @Column(name = "empty_leaf", nullable = false, updatable = false)
    private boolean emptyLeaf;

    @Transient
    private boolean newEntity = true;

    protected MerkleLeaf() {
    }

    public MerkleLeaf(
            UUID id,
            UUID treeId,
            UUID nodeId,
            UUID accountId,
            int leafIndex,
            long balanceMinor,
            String saltHex,
            String leafHash,
            boolean emptyLeaf) {
        this.id = id;
        this.treeId = treeId;
        this.nodeId = nodeId;
        this.accountId = accountId;
        this.leafIndex = leafIndex;
        this.balanceMinor = balanceMinor;
        this.saltHex = saltHex;
        this.leafHash = leafHash;
        this.emptyLeaf = emptyLeaf;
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
        throw new IllegalStateException("Merkle leaves are immutable");
    }

    @Override
    public UUID getId() {
        return id;
    }

    public UUID getTreeId() {
        return treeId;
    }

    public UUID getNodeId() {
        return nodeId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public int getLeafIndex() {
        return leafIndex;
    }

    public long getBalanceMinor() {
        return balanceMinor;
    }

    public String getSaltHex() {
        return saltHex;
    }

    public String getLeafHash() {
        return leafHash;
    }

    public boolean isEmptyLeaf() {
        return emptyLeaf;
    }
}
