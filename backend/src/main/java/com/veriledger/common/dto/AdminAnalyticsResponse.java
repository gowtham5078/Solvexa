package com.veriledger.common.dto;

import com.veriledger.proof.dto.ProofRecordResponse;
import com.veriledger.snapshot.dto.SnapshotResponse;

import java.util.List;

public record AdminAnalyticsResponse(
        String currency,
        long totalLiabilitiesMinor,
        long totalInternalBankAssetsMinor,
        Long latestAttestedAssetsMinor,
        Double solvencyCoveragePercent,
        long totalCustomers,
        int totalAccounts,
        int activeAccounts,
        int frozenAccounts,
        int closedAccounts,
        int pendingAuditReviews,
        int totalSnapshots,
        long totalTransactions,
        long failedTransactions,
        SnapshotResponse latestSnapshot,
        ProofRecordResponse latestProof,
        List<DailyTransactionPoint> dailyFlows,
        List<SnapshotCoveragePoint> snapshotHistory
) {
    public record DailyTransactionPoint(
            String date,
            long depositsMinor,
            long withdrawalsMinor,
            long transfersMinor,
            long transactionCount
    ) {
    }

    public record SnapshotCoveragePoint(
            String snapshotId,
            String createdAt,
            long liabilitiesMinor,
            long assetsMinor,
            double coveragePercent,
            String reviewStatus
    ) {
    }
}
