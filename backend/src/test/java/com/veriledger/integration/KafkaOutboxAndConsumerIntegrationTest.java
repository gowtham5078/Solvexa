package com.veriledger.integration;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.account.service.AccountService;
import com.veriledger.events.consumer.AuditEventConsumer;
import com.veriledger.events.consumer.ConsumerFailureLogRepository;
import com.veriledger.events.consumer.IdempotentEventProcessor;
import com.veriledger.events.consumer.ProcessedEventRepository;
import com.veriledger.events.consumer.ReconciliationEventConsumer;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxEvent;
import com.veriledger.events.outbox.OutboxEventRepository;
import com.veriledger.events.outbox.OutboxPublisher;
import com.veriledger.events.outbox.OutboxStatus;
import com.veriledger.identity.dto.AuthResponse;
import com.veriledger.identity.dto.RegisterRequest;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.service.AuthService;
import com.veriledger.transaction.dto.DepositRequest;
import com.veriledger.transaction.dto.TransactionResponse;
import com.veriledger.transaction.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@EmbeddedKafka(
        partitions = 1,
        topics = {
                KafkaTopics.TRANSACTION_EVENTS,
                KafkaTopics.TRANSACTION_EVENTS_DLT,
                KafkaTopics.LEDGER_EVENTS,
                KafkaTopics.LEDGER_EVENTS_DLT,
                KafkaTopics.RECONCILIATION_EVENTS,
                KafkaTopics.SNAPSHOT_EVENTS,
                KafkaTopics.AUDIT_EVENTS,
                KafkaTopics.AUDIT_EVENTS_DLT,
                KafkaTopics.ATTESTATION_EVENTS,
                KafkaTopics.PROOF_EVENTS
        }
)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_kafka_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "app.kafka.enabled=true",
        "app.outbox.poll-interval-ms=600000",
        "app.audit.verification-enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaOutboxAndConsumerIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private ConsumerFailureLogRepository consumerFailureLogRepository;

    @Autowired
    private IdempotentEventProcessor idempotentEventProcessor;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void transactionalOutboxPublishesAndIdempotentConsumersDeduplicateAndRouteFailuresToDlt() throws Exception {
        AuthResponse auth = authService.register(new RegisterRequest(
                "Kafka User", "kafka.user@veriledger.test", "StrongPass123!"
        ));
        AccountResponse account = accountService.createAccount(auth.user().id(), new CreateAccountRequest("INR"));

        String idempotencyKey = "kafka-dep-" + UUID.randomUUID();
        TransactionResponse tx = transactionService.deposit(
                auth.user().id(),
                Role.CUSTOMER,
                idempotencyKey,
                new DepositRequest(account.id(), 500_000L, "INR", idempotencyKey)
        );

        // 1. Outbox records committed atomically in PENDING state
        List<OutboxEvent> txOutboxEvents = outboxEventRepository.findAllByAggregateIdOrderByCreatedAtAsc(tx.id());
        assertThat(txOutboxEvents).hasSize(2); // TRANSACTION_COMPLETED + LEDGER_POSTED
        assertThat(txOutboxEvents).allSatisfy(evt -> assertThat(evt.getStatus()).isEqualTo(OutboxStatus.PENDING));

        // 2. OutboxPublisher sends pending events to Kafka and marks them PUBLISHED
        int published = outboxPublisher.publishPendingBatch();
        assertThat(published).isGreaterThanOrEqualTo(3); // account/deposit audit + tx + ledger
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).isZero();

        // 3. Consumers process transaction-events and audit-events idempotently
        waitUntil(Duration.ofSeconds(15), () ->
                processedEventRepository.countByConsumerName(ReconciliationEventConsumer.CONSUMER_NAME) >= 1
                        && processedEventRepository.countByConsumerName(AuditEventConsumer.CONSUMER_NAME) >= 1
        );

        long reconProcessedCount = processedEventRepository.countByConsumerName(ReconciliationEventConsumer.CONSUMER_NAME);
        OutboxEvent txEvent = txOutboxEvents.stream()
                .filter(e -> KafkaTopics.TRANSACTION_EVENTS.equals(e.getTopic()))
                .findFirst()
                .orElseThrow();

        // 4. Re-delivering the exact same event must NOT execute business handler twice
        AtomicInteger businessCalls = new AtomicInteger(0);
        boolean firstDuplicate = idempotentEventProcessor.processOnce(
                ReconciliationEventConsumer.CONSUMER_NAME,
                KafkaTopics.TRANSACTION_EVENTS,
                txEvent.getPayload(),
                evt -> businessCalls.incrementAndGet()
        );
        assertThat(firstDuplicate).isFalse();
        assertThat(businessCalls.get()).isZero();
        assertThat(processedEventRepository.countByConsumerName(ReconciliationEventConsumer.CONSUMER_NAME))
                .isEqualTo(reconProcessedCount);

        // Also verify redelivering over Kafka topic directly does not add duplicate processed_events rows
        kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, tx.id().toString(), txEvent.getPayload()).get();
        Thread.sleep(500);
        assertThat(processedEventRepository.countByConsumerName(ReconciliationEventConsumer.CONSUMER_NAME))
                .isEqualTo(reconProcessedCount);

        // 5. Poison/malformed message is routed to .DLT and logged in consumer_failure_logs
        long failuresBefore = consumerFailureLogRepository.count();
        kafkaTemplate.send(KafkaTopics.TRANSACTION_EVENTS, "bad-key", "{not-valid-json").get();
        waitUntil(Duration.ofSeconds(15), () -> consumerFailureLogRepository.count() > failuresBefore);
    }

    private void waitUntil(Duration timeout, Check condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (condition.evaluate()) {
                return;
            }
            Thread.sleep(150);
        }
        assertThat(condition.evaluate()).isTrue();
    }

    @FunctionalInterface
    private interface Check {
        boolean evaluate();
    }
}
