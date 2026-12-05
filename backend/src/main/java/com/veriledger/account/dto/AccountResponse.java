package com.veriledger.account.dto;

import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;

import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        UUID userId,
        String ownerName,
        String ownerEmail,
        String accountNumber,
        String currency,
        AccountStatus status,
        UUID ledgerAccountId,
        Instant createdAt
) {
    public static AccountResponse from(Account account, UUID ledgerAccountId) {
        return new AccountResponse(
                account.getId(),
                account.getUser().getId(),
                account.getUser().getName(),
                account.getUser().getEmail(),
                account.getAccountNumber(),
                account.getCurrency(),
                account.getStatus(),
                ledgerAccountId,
                account.getCreatedAt()
        );
    }
}
