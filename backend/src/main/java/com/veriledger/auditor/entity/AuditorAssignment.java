package com.veriledger.auditor.entity;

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
@Table(name = "auditor_assignments")
public class AuditorAssignment {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "auditor_id", nullable = false, updatable = false)
    private UUID auditorId;

    @Column(name = "snapshot_id", nullable = false, updatable = false)
    private UUID snapshotId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private AssignmentStatus status;

    @Column(name = "assigned_by", nullable = false, updatable = false)
    private UUID assignedBy;

    @Column(name = "assigned_at", nullable = false, updatable = false)
    private Instant assignedAt;

    protected AuditorAssignment() {
    }

    public AuditorAssignment(UUID id, UUID auditorId, UUID snapshotId, UUID assignedBy) {
        this.id = id;
        this.auditorId = auditorId;
        this.snapshotId = snapshotId;
        this.status = AssignmentStatus.ASSIGNED;
        this.assignedBy = assignedBy;
    }

    @PrePersist
    void onCreate() {
        if (this.assignedAt == null) {
            this.assignedAt = Instant.now();
        }
    }

    public void markCompleted() {
        this.status = AssignmentStatus.COMPLETED;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAuditorId() {
        return auditorId;
    }

    public UUID getSnapshotId() {
        return snapshotId;
    }

    public AssignmentStatus getStatus() {
        return status;
    }

    public UUID getAssignedBy() {
        return assignedBy;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }
}
