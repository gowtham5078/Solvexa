package com.veriledger.audit.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "sequence_number", nullable = false, unique = true, updatable = false)
    private long sequenceNumber;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Column(name = "action", nullable = false, updatable = false, length = 64)
    private String action;

    @Column(name = "entity_type", nullable = false, updatable = false, length = 64)
    private String entityType;

    @Column(name = "entity_id", updatable = false)
    private UUID entityId;

    @Column(name = "event_payload", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String eventPayload;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "correlation_id", nullable = false, updatable = false, length = 128)
    private String correlationId;

    @Column(name = "previous_hash", nullable = false, updatable = false, length = 64)
    private String previousHash;

    @Column(name = "event_hash", nullable = false, unique = true, updatable = false, length = 64)
    private String eventHash;

    protected AuditEvent() {
    }

    public AuditEvent(
            UUID id,
            long sequenceNumber,
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String eventPayload,
            Instant occurredAt,
            String correlationId,
            String previousHash,
            String eventHash) {
        this.id = id;
        this.sequenceNumber = sequenceNumber;
        this.actorId = actorId;
        this.action = action;
        this.entityType = entityType;
        this.entityId = entityId;
        this.eventPayload = eventPayload;
        this.occurredAt = occurredAt;
        this.correlationId = correlationId;
        this.previousHash = previousHash;
        this.eventHash = eventHash;
    }

    @PreUpdate
    @PreRemove
    void rejectMutation() {
        throw new IllegalStateException("Audit events are append-only and cannot be modified or deleted");
    }

    public UUID getId() {
        return id;
    }

    public long getSequenceNumber() {
        return sequenceNumber;
    }

    public UUID getActorId() {
        return actorId;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public UUID getEntityId() {
        return entityId;
    }

    public String getEventPayload() {
        return eventPayload;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public String getPreviousHash() {
        return previousHash;
    }

    public String getEventHash() {
        return eventHash;
    }
}
