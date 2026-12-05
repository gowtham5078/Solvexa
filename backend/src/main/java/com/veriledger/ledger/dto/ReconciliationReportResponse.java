package com.veriledger.ledger.dto;

import java.time.Instant;
import java.util.List;

public record ReconciliationReportResponse(
        String currency,
        long globalTotalDebitsMinor,
        long globalTotalCreditsMinor,
        boolean debitsEqualCredits,
        long totalBankCashAssetsMinor,
        long totalCustomerLiabilitiesMinor,
        long sumOfIndividualCustomerBalancesMinor,
        boolean liabilitiesConsistent,
        boolean solvent,
        int customerAccountCount,
        List<AccountBalanceResponse> customerBalances,
        Instant reconciledAt
) {
}
