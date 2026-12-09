package com.veriledger.events.consumer;

import com.veriledger.common.metrics.VeriLedgerMetrics;
import com.veriledger.events.model.KafkaTopics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class DeadLetterConsumer {

    public static final String CONSUMER_NAME = "dlt-consumer";
    private static final Logger log = LoggerFactory.getLogger(DeadLetterConsumer.class);

    private final ConsumerFailureLogRepository failureLogRepository;
    private final IdempotentEventProcessor eventProcessor;
    private final VeriLedgerMetrics metrics;

    @Autowired
    public DeadLetterConsumer(
            ConsumerFailureLogRepository failureLogRepository,
            IdempotentEventProcessor eventProcessor,
            VeriLedgerMetrics metrics) {
        this.failureLogRepository = failureLogRepository;
        this.eventProcessor = eventProcessor;
        this.metrics = metrics;
    }

    public DeadLetterConsumer(ConsumerFailureLogRepository failureLogRepository) {
        this(failureLogRepository, null, null);
    }

    @KafkaListener(
            topics = {
                    KafkaTopics.TRANSACTION_EVENTS_DLT,
                    KafkaTopics.LEDGER_EVENTS_DLT,
                    KafkaTopics.RECONCILIATION_EVENTS_DLT,
                    KafkaTopics.SNAPSHOT_EVENTS_DLT,
                    KafkaTopics.AUDIT_EVENTS_DLT,
                    KafkaTopics.ATTESTATION_EVENTS_DLT,
                    KafkaTopics.PROOF_EVENTS_DLT
            },
            groupId = "veriledger-dlt"
    )
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        String eventId = null;
        var header = record.headers().lastHeader("eventId");
        if (header != null && header.value() != null) {
            eventId = new String(header.value(), StandardCharsets.UTF_8);
        }
        String finalEventId = eventId;
        Runnable persistAction = () -> {
            log.error("Dead-letter message received on topic={} key={} eventId={}",
                    record.topic(), record.key(), finalEventId);
            failureLogRepository.save(new ConsumerFailureLog(
                    CONSUMER_NAME,
                    record.topic(),
                    finalEventId,
                    record.value(),
                    "Routed to dead-letter topic"
            ));
            if (metrics != null) {
                metrics.recordKafkaDlt(record.topic());
            }
        };

        if (eventProcessor != null) {
            try {
                eventProcessor.processOnce(CONSUMER_NAME, record.topic(), record.value(), ignored -> persistAction.run());
                return;
            } catch (IllegalArgumentException malformed) {
                // Malformed non-JSON DLT payloads are still recorded once with fallback logging
            }
        }
        persistAction.run();
    }
}
