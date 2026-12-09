package com.veriledger.snapshot.dto;

import java.util.List;
import java.util.UUID;

public record PopulationCompletenessReport(
        String currency,
        long ledgerWatermark,
        int registryTotalAccounts,
        int activeAccountsCount,
        int frozenAccountsCount,
        int closedAccountsCount,
        int closedNonZeroAccountsCount,
        int includedAccountsCount,
        int customerLiabilityLedgersCount,
        List<UUID> missingLedgerMappingAccountIds,
        List<UUID> orphanLedgerAccountIds,
        List<UUID> duplicateAccountIds,
        List<UUID> excludedClosedAccountIds,
        boolean debitsEqualCreditsAtWatermark,
        boolean liabilitiesMatchLedgerAtWatermark,
        boolean zeroNonCompletedEntriesAtWatermark,
        boolean populationComplete,
        List<String> discrepancies
) {
}
