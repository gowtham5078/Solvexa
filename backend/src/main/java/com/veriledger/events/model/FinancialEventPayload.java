package com.veriledger.events.model;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record FinancialEventPayload(
        String eventId,
        String eventVersion,
        String eventType,
        UUID transactionId,
        UUID aggregateId,
        String aggregateType,
        Long amountMinor,
        String currency,
        Instant timestamp,
        Map<String, Object> metadata
) {
    public static final String CURRENT_VERSION = "1.0";

    public static FinancialEventPayload of(
            String eventId,
            String eventType,
            UUID transactionId,
            UUID aggregateId,
            String aggregateType,
            Long amountMinor,
            String currency,
            Instant timestamp,
            Map<String, Object> metadata) {
        return new FinancialEventPayload(
                eventId,
                CURRENT_VERSION,
                eventType,
                transactionId,
                aggregateId,
                aggregateType,
                amountMinor,
                currency,
                timestamp != null ? timestamp : Instant.now(),
                metadata != null ? metadata : Map.of()
        );
    }
}
