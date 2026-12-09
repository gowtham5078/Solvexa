package com.veriledger.ledger.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.ledger.dto.AccountBalanceResponse;
import com.veriledger.ledger.dto.AdminLedgerAccountResponse;
import com.veriledger.ledger.dto.DebitCreditTotalsResponse;
import com.veriledger.ledger.dto.LedgerEntryResponse;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.ledger.dto.ReversalRequest;
import com.veriledger.ledger.dto.ReversalResponse;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.service.LedgerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/ledger")
public class AdminLedgerController {

    private final LedgerService ledgerService;

    public AdminLedgerController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping("/reconcile")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<ReconciliationReportResponse>> reconcile(
            @RequestParam(defaultValue = "INR") String currency) {
        return ResponseEntity.ok(ApiResponse.ok(ledgerService.reconcile(currency)));
    }

    @GetMapping("/liabilities")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<List<AccountBalanceResponse>>> getCustomerLiabilities(
            @RequestParam(defaultValue = "INR") String currency) {
        return ResponseEntity.ok(ApiResponse.ok(ledgerService.getCustomerLiabilities(currency)));
    }

    @GetMapping("/totals")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<DebitCreditTotalsResponse>> getTotals(
            @RequestParam(defaultValue = "INR") String currency) {
        return ResponseEntity.ok(ApiResponse.ok(ledgerService.getTotalDebitsAndCredits(currency)));
    }

    @PostMapping("/reversals")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<ReversalResponse>> reverseTransaction(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ReversalRequest request) {
        ReversalResponse response = ledgerService.reverseTransaction(principal.getId(), idempotencyKey, request);
        HttpStatus status = response.reversalTransaction().idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.ok("Ledger reversal recorded", response));
    }

    @GetMapping("/accounts")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<List<AdminLedgerAccountResponse>>> getLedgerAccounts(
            @RequestParam(defaultValue = "INR") String currency) {
        return ResponseEntity.ok(ApiResponse.ok(ledgerService.getAdminLedgerAccounts(currency)));
    }

    @GetMapping("/entries")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<PagedResponse<LedgerEntryResponse>>> getLedgerEntries(
            @RequestParam(required = false) UUID ledgerAccountId,
            @RequestParam(required = false) EntrySide side,
            @RequestParam(required = false) UUID transactionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.ok(
                ledgerService.getLedgerEntriesPaged(ledgerAccountId, side, transactionId, page, size)
        ));
    }
}
