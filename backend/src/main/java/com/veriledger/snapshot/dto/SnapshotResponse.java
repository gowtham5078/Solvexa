package com.veriledger.snapshot.dto;

import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.entity.SnapshotStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SnapshotResponse(
        UUID id,
        String currency,
        Instant cutoffTime,
        long ledgerWatermark,
        int accountCount,
        long totalLiabilitiesMinor,
        long totalBankAssetsMinor,
        SnapshotStatus status,
        SnapshotReviewStatus reviewStatus,
        UUID approvedReviewId,
        boolean reconciliationPassed,
        UUID supersedesSnapshotId,
        String creationReason,
        PopulationCompletenessReport populationEvidence,
        List<SnapshotBalanceResponse> balances,
        UUID createdBy,
        Instant createdAt
) {
    public static SnapshotResponse from(
            FinancialSnapshot snapshot,
            PopulationCompletenessReport evidence,
            List<SnapshotBalanceResponse> balances) {
        return new SnapshotResponse(
                snapshot.getId(),
                snapshot.getCurrency(),
                snapshot.getCutoffTime(),
                snapshot.getLedgerWatermark(),
                snapshot.getAccountCount(),
                snapshot.getTotalLiabilitiesMinor(),
                snapshot.getTotalBankAssetsMinor(),
                snapshot.getStatus(),
                snapshot.getReviewStatus(),
                snapshot.getApprovedReviewId(),
                snapshot.isReconciliationPassed(),
                snapshot.getSupersedesSnapshotId(),
                snapshot.getCreationReason(),
                evidence,
                balances,
                snapshot.getCreatedBy(),
                snapshot.getCreatedAt()
        );
    }
}
