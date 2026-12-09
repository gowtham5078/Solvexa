package com.veriledger.snapshot.dto;

import com.veriledger.snapshot.entity.SnapshotBalance;

import java.util.UUID;

public record SnapshotBalanceResponse(
        UUID id,
        UUID accountId,
        UUID ledgerAccountId,
        String accountNumber,
        String currency,
        long totalCreditsMinor,
        long totalDebitsMinor,
        long balanceMinor
) {
    public static SnapshotBalanceResponse from(SnapshotBalance sb) {
        return new SnapshotBalanceResponse(
                sb.getId(),
                sb.getAccount().getId(),
                sb.getLedgerAccount().getId(),
                sb.getAccountNumber(),
                sb.getCurrency(),
                sb.getTotalCreditsMinor(),
                sb.getTotalDebitsMinor(),
                sb.getBalanceMinor()
        );
    }
}
