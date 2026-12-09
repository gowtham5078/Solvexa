package com.veriledger.ledger.dto;

import com.veriledger.transaction.dto.TransactionResponse;

public record ReversalResponse(
        TransactionResponse originalTransaction,
        TransactionResponse reversalTransaction,
        TransactionResponse correctedTransaction
) {
}
