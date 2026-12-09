package com.veriledger.transaction.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.transaction.dto.CustomerTransactionSummaryResponse;
import com.veriledger.transaction.dto.DepositRequest;
import com.veriledger.transaction.dto.TransactionResponse;
import com.veriledger.transaction.dto.TransferRequest;
import com.veriledger.transaction.dto.WithdrawalRequest;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.entity.TransactionType;
import com.veriledger.transaction.service.TransactionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @PostMapping("/deposit")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<TransactionResponse>> deposit(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        TransactionResponse response = transactionService.deposit(
                principal.getId(), principal.getRole(), idempotencyKey, request);
        HttpStatus status = response.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = response.idempotentReplay() ? "Idempotent replay: deposit already recorded" : "Deposit completed";
        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }

    @PostMapping("/withdraw")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<TransactionResponse>> withdraw(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request) {
        TransactionResponse response = transactionService.withdraw(
                principal.getId(), principal.getRole(), idempotencyKey, request);
        HttpStatus status = response.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = response.idempotentReplay() ? "Idempotent replay: withdrawal already recorded" : "Withdrawal completed";
        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }

    @PostMapping("/transfer")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<TransactionResponse>> transfer(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        TransactionResponse response = transactionService.transfer(
                principal.getId(), principal.getRole(), idempotencyKey, request);
        HttpStatus status = response.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = response.idempotentReplay() ? "Idempotent replay: transfer already recorded" : "Transfer completed";
        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<TransactionResponse>>> getMyTransactions(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(transactionService.getMyTransactions(principal.getId())));
    }

    @GetMapping("/account/{accountId}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<List<TransactionResponse>>> getAccountTransactions(
            @PathVariable UUID accountId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                transactionService.getAccountTransactions(accountId, principal.getId(), principal.getRole())
        ));
    }

    @GetMapping("/me/paged")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<PagedResponse<TransactionResponse>>> getMyTransactionsPaged(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        return ResponseEntity.ok(ApiResponse.ok(
                transactionService.getMyTransactionsPaged(
                        principal.getId(), accountId, type, status, search, page, size)
        ));
    }

    @GetMapping("/me/summary")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<CustomerTransactionSummaryResponse>> getMySummary(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "6") int months) {
        return ResponseEntity.ok(ApiResponse.ok(
                transactionService.getCustomerSummary(principal.getId(), months)
        ));
    }
}
