package com.veriledger.common.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class VeriLedgerMetrics {

    private final MeterRegistry registry;
    private final Timer snapshotTimer;
    private final Timer proofGenerationTimer;
    private final Timer auditReviewTimer;
    private final Counter reconciliationDiscrepancyCounter;
    private final Counter proofGenerationFailureCounter;
    private final Counter outboxPublishedCounter;
    private final Counter outboxFailedCounter;
    private final Counter kafkaDltCounter;
    private final AtomicInteger auditChainValidGauge = new AtomicInteger(1);
    private final AtomicLong auditEventsCheckedGauge = new AtomicLong(0);

    public VeriLedgerMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.snapshotTimer = Timer.builder("veriledger.snapshots.duration")
                .description("Time spent generating and reconciling financial snapshots")
                .register(registry);
        this.proofGenerationTimer = Timer.builder("veriledger.zk.proof.generation")
                .description("Groth16 zero-knowledge solvency proof generation latency")
                .register(registry);
        this.auditReviewTimer = Timer.builder("veriledger.auditor.review.duration")
                .description("Duration from auditor assignment to review completion")
                .register(registry);
        this.reconciliationDiscrepancyCounter = Counter.builder("veriledger.reconciliation.discrepancies")
                .description("Count of ledger or snapshot reconciliation discrepancies detected")
                .register(registry);
        this.proofGenerationFailureCounter = Counter.builder("veriledger.zk.proof.generation.failures")
                .description("Count of failed ZK solvency proof generation attempts")
                .register(registry);
        this.outboxPublishedCounter = Counter.builder("veriledger.outbox.published")
                .description("Count of outbox events successfully published to Kafka")
                .register(registry);
        this.outboxFailedCounter = Counter.builder("veriledger.outbox.failed")
                .description("Count of outbox event delivery failures")
                .register(registry);
        this.kafkaDltCounter = Counter.builder("veriledger.kafka.dlt")
                .description("Count of messages routed to dead-letter topics")
                .register(registry);

        Gauge.builder("veriledger.audit.chain.valid", auditChainValidGauge, AtomicInteger::get)
                .description("1 if latest audit hash-chain verification passed, 0 if broken")
                .register(registry);
        Gauge.builder("veriledger.audit.chain.events", auditEventsCheckedGauge, AtomicLong::get)
                .description("Number of events validated in latest audit hash-chain check")
                .register(registry);
    }

    public void recordSnapshotDuration(Duration duration, boolean passed) {
        snapshotTimer.record(duration);
        Counter.builder("veriledger.snapshots.generated")
                .tag("passed", String.valueOf(passed))
                .register(registry)
                .increment();
        if (!passed) {
            reconciliationDiscrepancyCounter.increment();
        }
    }

    public void recordReconciliationDiscrepancy() {
        reconciliationDiscrepancyCounter.increment();
    }

    public void recordProofGeneration(long durationMs, boolean solvent) {
        proofGenerationTimer.record(Duration.ofMillis(Math.max(0L, durationMs)));
        Counter.builder("veriledger.zk.proof.generated")
                .tag("solvent", String.valueOf(solvent))
                .register(registry)
                .increment();
    }

    public void recordProofGenerationFailure() {
        proofGenerationFailureCounter.increment();
    }

    public void recordProofVerification(String outcome) {
        Counter.builder("veriledger.zk.proof.verifications")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }

    public void recordAuditReviewDuration(Duration duration, String decision) {
        if (!duration.isNegative()) {
            auditReviewTimer.record(duration);
        }
        Counter.builder("veriledger.auditor.reviews")
                .tag("decision", decision)
                .register(registry)
                .increment();
    }

    public void recordTransaction(String type, String status) {
        Counter.builder("veriledger.transactions")
                .tag("type", type)
                .tag("status", status)
                .register(registry)
                .increment();
    }

    public void recordOutboxPublished(int count) {
        if (count > 0) {
            outboxPublishedCounter.increment(count);
        }
    }

    public void recordOutboxFailed() {
        outboxFailedCounter.increment();
    }

    public void recordKafkaDlt(String topic) {
        kafkaDltCounter.increment();
        Counter.builder("veriledger.kafka.dlt.topic")
                .tag("topic", topic)
                .register(registry)
                .increment();
    }

    public void recordAuditChainVerification(boolean valid, long checkedEvents) {
        auditChainValidGauge.set(valid ? 1 : 0);
        auditEventsCheckedGauge.set(checkedEvents);
    }
}
