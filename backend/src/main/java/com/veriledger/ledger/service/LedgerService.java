package com.veriledger.ledger.service;

import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.ledger.dto.AccountBalanceResponse;
import com.veriledger.ledger.dto.AdminLedgerAccountResponse;
import com.veriledger.ledger.dto.DebitCreditTotalsResponse;
import com.veriledger.ledger.dto.JournalLine;
import com.veriledger.ledger.dto.LedgerEntryResponse;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.ledger.dto.ReversalRequest;
import com.veriledger.ledger.dto.ReversalResponse;
import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.transaction.entity.FinancialTransaction;

import java.util.List;
import java.util.UUID;

public interface LedgerService {

    List<LedgerEntry> postJournal(FinancialTransaction transaction, List<JournalLine> lines);

    void rejectEntryUpdate(UUID entryId);

    void rejectEntryDeletion(UUID entryId);

    AccountBalanceResponse getAccountBalance(UUID accountId, UUID requesterId, Role requesterRole);

    List<AccountBalanceResponse> getCustomerLiabilities(String currency);

    long getTotalCustomerLiabilitiesMinor(String currency);

    DebitCreditTotalsResponse getTotalDebitsAndCredits(String currency);

    ReconciliationReportResponse reconcile(String currency);

    List<LedgerEntryResponse> getTransactionEntries(UUID transactionId, UUID requesterId, Role requesterRole);

    ReversalResponse reverseTransaction(UUID actorUserId, String idempotencyKeyHeader, ReversalRequest request);

    List<AdminLedgerAccountResponse> getAdminLedgerAccounts(String currency);

    PagedResponse<LedgerEntryResponse> getLedgerEntriesPaged(
            UUID ledgerAccountId,
            EntrySide side,
            UUID transactionId,
            int page,
            int size
    );
}
