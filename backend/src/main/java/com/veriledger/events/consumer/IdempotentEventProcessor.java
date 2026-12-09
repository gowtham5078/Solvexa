package com.veriledger.events.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.events.model.FinancialEventPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Consumer;

@Component
public class IdempotentEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(IdempotentEventProcessor.class);

    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public IdempotentEventProcessor(
            ProcessedEventRepository processedEventRepository,
            ObjectMapper objectMapper) {
        this(processedEventRepository, objectMapper, null);
    }

    @Autowired
    public IdempotentEventProcessor(
            ProcessedEventRepository processedEventRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    }

    public boolean processOnce(
            String consumerName,
            String topic,
            String rawPayload,
            Consumer<FinancialEventPayload> handler) {
        FinancialEventPayload event = deserialize(rawPayload);
        if (event.eventId() == null || event.eventId().isBlank()) {
            throw new IllegalArgumentException("Event payload missing eventId");
        }

        try {
            if (transactionTemplate != null) {
                Boolean executed = transactionTemplate.execute(status -> executeIdempotently(consumerName, topic, event, handler));
                return Boolean.TRUE.equals(executed);
            }
            return executeIdempotently(consumerName, topic, event, handler);
        } catch (DataIntegrityViolationException ex) {
            log.info("Concurrent duplicate detected for eventId={} consumer={}", event.eventId(), consumerName);
            return false;
        }
    }

    private boolean executeIdempotently(
            String consumerName,
            String topic,
            FinancialEventPayload event,
            Consumer<FinancialEventPayload> handler) {
        if (processedEventRepository.existsByConsumerNameAndEventId(consumerName, event.eventId())) {
            log.info("Skipping duplicate eventId={} for consumer={} on topic={}",
                    event.eventId(), consumerName, topic);
            return false;
        }
        handler.accept(event);
        processedEventRepository.saveAndFlush(new ProcessedEvent(consumerName, event.eventId(), topic));
        return true;
    }

    private FinancialEventPayload deserialize(String rawPayload) {
        try {
            return objectMapper.readValue(rawPayload, FinancialEventPayload.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Malformed financial event JSON", ex);
        }
    }
}
