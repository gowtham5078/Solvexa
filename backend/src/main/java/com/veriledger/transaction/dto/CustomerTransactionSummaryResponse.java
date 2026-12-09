package com.veriledger.transaction.dto;

import java.util.List;

public record CustomerTransactionSummaryResponse(
        long totalBalanceMinor,
        int activeAccountCount,
        int totalAccountCount,
        long totalTransactionCount,
        long monthlyDepositsMinor,
        long monthlyWithdrawalsMinor,
        List<MonthlyFlowBucket> monthlyBuckets
) {
    public record MonthlyFlowBucket(
            String month,
            long depositsMinor,
            long withdrawalsMinor,
            long transfersInMinor,
            long transfersOutMinor
    ) {
    }
}
