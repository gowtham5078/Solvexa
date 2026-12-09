package com.veriledger.events.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.events.model.FinancialEventPayload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class OutboxServiceImpl implements OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public OutboxServiceImpl(OutboxEventRepository outboxEventRepository, ObjectMapper objectMapper) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent enqueue(
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String topic,
            String partitionKey,
            UUID transactionId,
            Long amountMinor,
            String currency,
            Map<String, Object> metadata) {
        UUID eventId = UUID.randomUUID();
        FinancialEventPayload envelope = FinancialEventPayload.of(
                eventId.toString(),
                eventType,
                transactionId,
                aggregateId,
                aggregateType,
                amountMinor,
                currency,
                Instant.now(),
                metadata
        );

        String serialized;
        try {
            serialized = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize financial event payload for outbox", ex);
        }

        return outboxEventRepository.save(new OutboxEvent(
                eventId,
                aggregateType,
                aggregateId,
                eventType,
                topic,
                partitionKey != null ? partitionKey : aggregateId.toString(),
                serialized
        ));
    }
}
