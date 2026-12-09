package com.veriledger.events.outbox;

import java.util.Map;
import java.util.UUID;

public interface OutboxService {

    OutboxEvent enqueue(
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String topic,
            String partitionKey,
            UUID transactionId,
            Long amountMinor,
            String currency,
            Map<String, Object> metadata
    );
}
