# Solvexa Financial Integrity & Double-Entry Accounting

## 1. Accounting Invariants
- **Strict Minor Units:** All monetary values use signed 64-bit integer minor units (`paise` for INR, suffix `*Minor`, mapped cleanly via `BigInteger`/`long` with `Math.addExact` / `Math.subtractExact`). Floating-point arithmetic (`float`/`double`) is never used for ledger posting or solvency math.
- **Double-Entry Balance Check:** `LedgerServiceImpl.postJournal` requires at least 2 journal lines per `FinancialTransaction`, strictly positive `amountMinor`, single currency across entries, and enforces $\sum \text{DEBIT} = \sum \text{CREDIT}$ before inserting immutable `LedgerEntry` rows.
- **Derived Customer Balances:** Customer balances are never stored as mutable columns on `accounts`; they are computed directly from immutable `ledger_entries` (`CREDITS - DEBITS` on `CUSTOMER_DEPOSIT_LIABILITY`).

## 2. Concurrency, Deadlock Prevention & Idempotency
- **Deterministic Lock Ordering:** Transfers lock source and destination `Account` records by ascending UUID, and lock `[bankCashLedgerId, sourceLedgerId, destinationLedgerId]` via `lockLedgerAccountsInDeterministicOrder(UUID...)` (sorted UUID `SELECT ... FOR UPDATE`).
- **Overdraft & Close Guards:** Withdrawals, transfers, and reversals verify resulting customer liability balance $\ge 0$ under row lock; `AccountServiceImpl.updateAccountStatus` locks the account & ledger before permitting `CLOSED` transition (requiring zero balance).
- **Idempotency & Replay Protection:**
  - `TransactionServiceImpl` and `LedgerServiceImpl.reverseTransaction` use `TransactionTemplate` so `DataIntegrityViolationException` on duplicate `idempotency_key` cleanly rolls back the write transaction and performs an outer-session idempotent replay check.
  - Replay checks validate matching operation type, account(s), amount (`409 Conflict` if mismatched, including `correctedAmountMinor` on reversals).
- **Non-Destructive Reversals:** Mistakes create compensating opposite-side `REVERSAL` journal entries (`reverseTransaction`) plus optional correction entries, preserving full audit history.

## 3. Point-in-Time Snapshot Watermark Consistency
- `SnapshotServiceImpl.generateSnapshot`:
  1. Locks `BANK_CASH_INR` (`FOR UPDATE`) to serialize against active ledger postings.
  2. Captures highest `ledger_sequence` watermark and computes all customer liability balances up to `watermark`.
  3. Verifies population completeness (zero missing ledger mappings, zero duplicate accounts, zero orphan liability ledgers, $\sum \text{Debits} = \sum \text{Credits}$ at watermark).
  4. Persists immutable `FinancialSnapshot` + `SnapshotBalance` rows (protected by `V7` & `V9` triggers).
