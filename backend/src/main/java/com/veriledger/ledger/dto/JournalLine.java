package com.veriledger.ledger.dto;

import com.veriledger.ledger.entity.EntrySide;
import com.veriledger.ledger.entity.LedgerAccount;

public record JournalLine(
        LedgerAccount ledgerAccount,
        EntrySide entrySide,
        long amountMinor
) {
}
