package com.veriledger.events.consumer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "consumer_failure_logs")
public class ConsumerFailureLog {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "consumer_name", nullable = false, updatable = false, length = 100)
    private String consumerName;

    @Column(name = "topic", nullable = false, updatable = false, length = 128)
    private String topic;

    @Column(name = "event_id", updatable = false, length = 128)
    private String eventId;

    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "error_message", nullable = false, updatable = false, length = 1000)
    private String errorMessage;

    @Column(name = "failed_at", nullable = false, updatable = false)
    private Instant failedAt;

    @Column(name = "resolved", nullable = false)
    private boolean resolved = false;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected ConsumerFailureLog() {
    }

    public ConsumerFailureLog(
            String consumerName,
            String topic,
            String eventId,
            String payload,
            String errorMessage) {
        this.id = UUID.randomUUID();
        this.consumerName = consumerName;
        this.topic = topic;
        this.eventId = eventId;
        this.payload = payload != null ? payload : "";
        this.errorMessage = errorMessage != null && errorMessage.length() > 1000
                ? errorMessage.substring(0, 1000)
                : (errorMessage != null ? errorMessage : "Unknown consumer error");
    }

    @PrePersist
    void onCreate() {
        if (this.failedAt == null) {
            this.failedAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public String getConsumerName() {
        return consumerName;
    }

    public String getTopic() {
        return topic;
    }

    public String getEventId() {
        return eventId;
    }

    public String getPayload() {
        return payload;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getFailedAt() {
        return failedAt;
    }

    public boolean isResolved() {
        return resolved;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public void markResolved() {
        this.resolved = true;
        this.resolvedAt = Instant.now();
    }
}
