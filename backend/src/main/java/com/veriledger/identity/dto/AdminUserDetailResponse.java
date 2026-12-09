package com.veriledger.identity.dto;

import com.veriledger.account.dto.AccountResponse;

import java.util.List;

public record AdminUserDetailResponse(
        UserResponse user,
        List<AccountResponse> accounts
) {
}
