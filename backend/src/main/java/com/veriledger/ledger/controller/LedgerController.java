package com.veriledger.ledger.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.ledger.dto.AccountBalanceResponse;
import com.veriledger.ledger.dto.LedgerEntryResponse;
import com.veriledger.ledger.service.LedgerService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {

    private final LedgerService ledgerService;

    public LedgerController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping("/accounts/{accountId}/balance")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<AccountBalanceResponse>> getAccountBalance(
            @PathVariable UUID accountId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                ledgerService.getAccountBalance(accountId, principal.getId(), principal.getRole())
        ));
    }

    @GetMapping("/transactions/{transactionId}/entries")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<LedgerEntryResponse>>> getTransactionEntries(
            @PathVariable UUID transactionId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                ledgerService.getTransactionEntries(transactionId, principal.getId(), principal.getRole())
        ));
    }
}
