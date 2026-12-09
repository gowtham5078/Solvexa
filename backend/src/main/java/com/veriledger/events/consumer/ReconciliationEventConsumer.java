package com.veriledger.events.consumer;

import com.veriledger.events.model.FinancialEventPayload;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class ReconciliationEventConsumer {

    public static final String CONSUMER_NAME = "reconciliation-consumer";
    private static final Logger log = LoggerFactory.getLogger(ReconciliationEventConsumer.class);

    private final IdempotentEventProcessor eventProcessor;
    private final LedgerEntryRepository ledgerEntryRepository;

    public ReconciliationEventConsumer(
            IdempotentEventProcessor eventProcessor,
            LedgerEntryRepository ledgerEntryRepository) {
        this.eventProcessor = eventProcessor;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    @KafkaListener(topics = KafkaTopics.TRANSACTION_EVENTS, groupId = "veriledger-reconciliation")
    public void onTransactionEvent(String payload) {
        eventProcessor.processOnce(
                CONSUMER_NAME,
                KafkaTopics.TRANSACTION_EVENTS,
                payload,
                this::verifyTransactionBalance
        );
    }

    private void verifyTransactionBalance(FinancialEventPayload event) {
        if (event.transactionId() == null) {
            return;
        }
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAsc(event.transactionId());
        long debits = entries.stream()
                .filter(e -> e.getEntrySide() == EntrySide.DEBIT)
                .mapToLong(LedgerEntry::getAmountMinor)
                .sum();
        long credits = entries.stream()
                .filter(e -> e.getEntrySide() == EntrySide.CREDIT)
                .mapToLong(LedgerEntry::getAmountMinor)
                .sum();

        if (entries.isEmpty() || debits != credits) {
            throw new IllegalStateException(
                    "Reconciliation check failed for tx=" + event.transactionId()
                            + " (debits=" + debits + ", credits=" + credits + ")"
            );
        }
        log.info("Reconciliation consumer verified tx={} eventId={} debits=credits={}",
                event.transactionId(), event.eventId(), debits);
    }
}
