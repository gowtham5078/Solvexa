package com.veriledger.events.consumer;

import com.veriledger.events.model.KafkaTopics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class AuditEventConsumer {

    public static final String CONSUMER_NAME = "audit-consumer";
    private static final Logger log = LoggerFactory.getLogger(AuditEventConsumer.class);

    private final IdempotentEventProcessor eventProcessor;

    public AuditEventConsumer(IdempotentEventProcessor eventProcessor) {
        this.eventProcessor = eventProcessor;
    }

    @KafkaListener(topics = KafkaTopics.AUDIT_EVENTS, groupId = "veriledger-audit")
    public void onAuditEvent(String payload) {
        eventProcessor.processOnce(
                CONSUMER_NAME,
                KafkaTopics.AUDIT_EVENTS,
                payload,
                event -> log.info("Audit consumer acknowledged eventId={} type={} aggregateId={}",
                        event.eventId(), event.eventType(), event.aggregateId())
        );
    }
}
