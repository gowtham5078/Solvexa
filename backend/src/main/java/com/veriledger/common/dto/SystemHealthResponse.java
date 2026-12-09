package com.veriledger.common.dto;

import java.time.Instant;

public record SystemHealthResponse(
        String applicationStatus,
        String databaseStatus,
        String redisStatus,
        boolean kafkaEnabled,
        long outboxPendingCount,
        long outboxPublishedCount,
        long outboxFailedCount,
        long consumerFailureCount,
        boolean auditChainValid,
        long auditCheckedEvents,
        long failedTransactionsCount,
        double zkProofGenerationCount,
        double zkProofGenerationMeanMs,
        double apiRequestCount,
        Instant checkedAt
) {
}
