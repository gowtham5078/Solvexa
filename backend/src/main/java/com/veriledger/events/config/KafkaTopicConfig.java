package com.veriledger.events.config;

import com.veriledger.events.model.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true")
public class KafkaTopicConfig {

    @Bean
    public NewTopic transactionEventsTopic() {
        return TopicBuilder.name(KafkaTopics.TRANSACTION_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic transactionEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.TRANSACTION_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic ledgerEventsTopic() {
        return TopicBuilder.name(KafkaTopics.LEDGER_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic ledgerEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.LEDGER_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic reconciliationEventsTopic() {
        return TopicBuilder.name(KafkaTopics.RECONCILIATION_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic reconciliationEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.RECONCILIATION_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic snapshotEventsTopic() {
        return TopicBuilder.name(KafkaTopics.SNAPSHOT_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic snapshotEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.SNAPSHOT_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic auditEventsTopic() {
        return TopicBuilder.name(KafkaTopics.AUDIT_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic auditEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.AUDIT_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic attestationEventsTopic() {
        return TopicBuilder.name(KafkaTopics.ATTESTATION_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic attestationEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.ATTESTATION_EVENTS_DLT).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic proofEventsTopic() {
        return TopicBuilder.name(KafkaTopics.PROOF_EVENTS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic proofEventsDltTopic() {
        return TopicBuilder.name(KafkaTopics.PROOF_EVENTS_DLT).partitions(1).replicas(1).build();
    }
}
