package com.veriledger.audit.dto;

import com.veriledger.audit.entity.AuditEvent;

import java.time.Instant;
import java.util.UUID;

public record AuditEventResponse(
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
        String eventHash
) {
    public static AuditEventResponse from(AuditEvent event) {
        return new AuditEventResponse(
                event.getId(),
                event.getSequenceNumber(),
                event.getActorId(),
                event.getAction(),
                event.getEntityType(),
                event.getEntityId(),
                event.getEventPayload(),
                event.getOccurredAt(),
                event.getCorrelationId(),
                event.getPreviousHash(),
                event.getEventHash()
        );
    }
}
