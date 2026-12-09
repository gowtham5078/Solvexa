package com.veriledger.audit.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "audit_chain_head")
public class AuditChainHead {

    @Id
    @Column(name = "id", nullable = false)
    private Integer id;

    @Column(name = "latest_sequence", nullable = false)
    private long latestSequence;

    @Column(name = "latest_hash", nullable = false, length = 64)
    private String latestHash;

    protected AuditChainHead() {
    }

    public Integer getId() {
        return id;
    }

    public long getLatestSequence() {
        return latestSequence;
    }

    public String getLatestHash() {
        return latestHash;
    }

    public void advance(long nextSequence, String nextHash) {
        this.latestSequence = nextSequence;
        this.latestHash = nextHash;
    }
}
