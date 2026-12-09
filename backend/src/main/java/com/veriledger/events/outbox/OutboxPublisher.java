package com.veriledger.events.outbox;

import com.veriledger.common.metrics.VeriLedgerMetrics;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate txTemplate;
    private final VeriLedgerMetrics metrics;
    private final int batchSize;
    private final int maxRetries;

    @Autowired
    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            PlatformTransactionManager transactionManager,
            VeriLedgerMetrics metrics,
            @Value("${app.outbox.batch-size:50}") int batchSize,
            @Value("${app.outbox.max-retries:5}") int maxRetries) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.txTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
        this.metrics = metrics;
        this.batchSize = batchSize;
        this.maxRetries = maxRetries;
    }

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            int batchSize,
            int maxRetries) {
        this(outboxEventRepository, kafkaTemplate, null, null, batchSize, maxRetries);
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
    public void scheduledPublish() {
        publishPendingBatch();
    }

    /**
     * Loads due events in a short read transaction, executes Kafka broker network I/O outside any
     * database lock, and updates delivery status in per-event short transactions so DB pool
     * connections are never held during broker timeouts.
     */
    public int publishPendingBatch() {
        List<OutboxEvent> due = loadDueEvents();
        if (due == null || due.isEmpty()) {
            return 0;
        }

        int publishedCount = 0;
        for (OutboxEvent event : due) {
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(
                        event.getTopic(),
                        event.getPartitionKey(),
                        event.getPayload()
                );
                record.headers().add("eventId", event.getId().toString().getBytes(StandardCharsets.UTF_8));
                record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
                record.headers().add("aggregateType", event.getAggregateType().getBytes(StandardCharsets.UTF_8));

                kafkaTemplate.send(record).get(10, TimeUnit.SECONDS);
                markPublishedInShortTx(event.getId());
                publishedCount++;
                log.debug("Published outbox event id={} topic={} type={}",
                        event.getId(), event.getTopic(), event.getEventType());
            } catch (Exception ex) {
                markFailureInShortTx(event.getId(), ex.getMessage());
                if (metrics != null) {
                    metrics.recordOutboxFailed();
                }
                log.warn("Failed to publish outbox event id={}: {}", event.getId(), ex.getMessage());
            }
        }
        if (metrics != null && publishedCount > 0) {
            metrics.recordOutboxPublished(publishedCount);
        }
        return publishedCount;
    }

    private List<OutboxEvent> loadDueEvents() {
        Instant now = Instant.now();
        if (txTemplate == null) {
            return outboxEventRepository.findDueEventsForUpdate(
                    OutboxStatus.PENDING, now, PageRequest.of(0, batchSize));
        }
        return txTemplate.execute(status -> {
            List<OutboxEvent> events = outboxEventRepository.findDueEventsForUpdate(
                    OutboxStatus.PENDING, now, PageRequest.of(0, batchSize));
            if (!events.isEmpty()) {
                String leaseToken = UUID.randomUUID().toString();
                Instant leaseUntil = Instant.now().plusSeconds(30);
                for (OutboxEvent ev : events) {
                    ev.claim(leaseToken, leaseUntil);
                }
                outboxEventRepository.saveAll(events);
            }
            return events;
        });
    }

    private void markPublishedInShortTx(UUID eventId) {
        Runnable update = () -> outboxEventRepository.findById(eventId).ifPresent(ev -> {
            ev.markPublished(Instant.now());
            outboxEventRepository.save(ev);
        });
        if (txTemplate != null) {
            txTemplate.executeWithoutResult(status -> update.run());
        } else {
            update.run();
        }
    }

    private void markFailureInShortTx(UUID eventId, String errorMessage) {
        Runnable update = () -> outboxEventRepository.findById(eventId).ifPresent(ev -> {
            long backoffSeconds = Math.min(60L, 2L << Math.min(ev.getRetryCount(), 5));
            ev.recordFailure(errorMessage, maxRetries, Instant.now().plusSeconds(backoffSeconds));
            outboxEventRepository.save(ev);
        });
        if (txTemplate != null) {
            txTemplate.executeWithoutResult(status -> update.run());
        } else {
            update.run();
        }
    }
}
