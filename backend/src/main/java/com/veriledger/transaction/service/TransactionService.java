package com.veriledger.transaction.service;

import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.transaction.dto.CustomerTransactionSummaryResponse;
import com.veriledger.transaction.dto.DepositRequest;
import com.veriledger.transaction.dto.TransactionResponse;
import com.veriledger.transaction.dto.TransferRequest;
import com.veriledger.transaction.dto.WithdrawalRequest;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;

import java.util.List;
import java.util.UUID;

public interface TransactionService {

    TransactionResponse deposit(UUID userId, Role role, String idempotencyKeyHeader, DepositRequest request);

    TransactionResponse withdraw(UUID userId, Role role, String idempotencyKeyHeader, WithdrawalRequest request);

    TransactionResponse transfer(UUID userId, Role role, String idempotencyKeyHeader, TransferRequest request);

    List<TransactionResponse> getMyTransactions(UUID userId);

    List<TransactionResponse> getAccountTransactions(UUID accountId, UUID requesterId, Role requesterRole);

    List<TransactionResponse> getAllTransactions();

    PagedResponse<TransactionResponse> getMyTransactionsPaged(
            UUID userId,
            UUID accountId,
            TransactionType type,
            TransactionStatus status,
            String search,
            int page,
            int size
    );

    PagedResponse<TransactionResponse> getAllTransactionsPaged(
            TransactionType type,
            TransactionStatus status,
            String search,
            int page,
            int size
    );

    CustomerTransactionSummaryResponse getCustomerSummary(UUID userId, int months);
}
