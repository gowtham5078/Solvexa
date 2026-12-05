package com.veriledger.account.service;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.dto.CreateAccountRequest;
import com.veriledger.identity.entity.Role;

import java.util.List;
import java.util.UUID;

public interface AccountService {

    AccountResponse createAccount(UUID userId, CreateAccountRequest request);

    List<AccountResponse> getAccountsForUser(UUID userId);

    AccountResponse getAccountById(UUID accountId, UUID requesterId, Role requesterRole);

    List<AccountResponse> getAllAccounts();
}
