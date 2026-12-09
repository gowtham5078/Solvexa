package com.veriledger.account.service;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.AccountStatementResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.account.dto.UpdateAccountStatusRequest;
import com.veriledger.identity.entity.Role;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AccountService {

    AccountResponse createAccount(UUID userId, CreateAccountRequest request);

    List<AccountResponse> getAccountsForUser(UUID userId);

    AccountResponse getAccountById(UUID accountId, UUID requesterId, Role requesterRole);

    List<AccountResponse> getAllAccounts();

    AccountResponse updateAccountStatus(UUID adminId, UUID accountId, UpdateAccountStatusRequest request);

    AccountStatementResponse getAccountStatement(UUID accountId, UUID requesterId, Role requesterRole, Instant from, Instant to);
}
