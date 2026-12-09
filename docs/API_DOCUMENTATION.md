# Solvexa REST API Documentation

Base URL: `http://localhost:8080`
Envelope format: All JSON responses wrap payloads in `ApiResponse<T>`:
```json
{
  "success": true,
  "message": "...",
  "data": { ... },
  "timestamp": "2026-12-08T..."
}
```
Validation errors & exceptions return `ApiError` (`status`, `error`, `message`, `path`, `timestamp`, optional `validationErrors`).

---

## 1. Health & Observability

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/v1/health` | Public | Core service, PostgreSQL (`SELECT 1`), Redis (`PING`), and Kafka status |
| `GET` | `/actuator/health` | Public | Spring Boot Actuator health probe |
| `GET` | `/actuator/prometheus` | `ADMIN` | Prometheus scrape metrics (HTTP latencies, ZK prover metrics, Redis metrics) |
| `GET` | `/api/v1/audit/events/paged` | `ADMIN`, `AUDITOR` | Paginated tamper-evident SHA-256 audit log events (`?page=0&size=50`) |

---

## 2. Authentication & Session Lifecycle (`/api/v1/auth`)

| Method | Path | Auth | Request / Response |
|---|---|---|---|
| `POST` | `/api/v1/auth/register` | Public | `{ name, email, password, confirmPassword }` → `AuthResponse` (`CUSTOMER` only) |
| `POST` | `/api/v1/auth/login` | Public | `{ email, password }` → `AuthResponse` (blocks disabled/locked accounts) |
| `POST` | `/api/v1/auth/activate` | Public | `{ email, invitationToken, password, confirmPassword }` → consumes invite token & returns `AuthResponse` |
| `GET` | `/api/v1/auth/me` | Authenticated | Returns current `UserResponse` profile |
| `POST` | `/api/v1/auth/logout` | Authenticated | Revokes current JWT `jti` in Redis until expiry |
| `POST` | `/api/v1/auth/change-password` | Authenticated | `{ currentPassword, newPassword, confirmPassword }` → updates BCrypt hash & clears `mustChangePassword` |

---

## 3. Customer Accounts & Statements (`/api/v1/accounts`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/v1/accounts` | `CUSTOMER`, `ADMIN` | Open a new `INR` custody account paired with a liability ledger account |
| `GET` | `/api/v1/accounts/me` | `CUSTOMER`, `ADMIN` | List caller's financial custody accounts |
| `GET` | `/api/v1/accounts/{accountId}` | `CUSTOMER`, `ADMIN` | Get account metadata (ownership enforced) |
| `GET` | `/api/v1/accounts/{accountId}/statement` | `CUSTOMER`, `ADMIN` | Query `?from=&to=` ISO timestamps → `AccountStatementResponse` with opening/closing balances and double-entry lines |

---

## 4. Financial Transactions & History (`/api/v1/transactions`)

All write endpoints support `Idempotency-Key` header deduplication and balance atomic double-entry ledger updates.

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/v1/transactions/deposit` | `CUSTOMER`, `ADMIN` | `{ accountId, amountMinor, currency }` (Credits liability, Debits Bank Cash Asset) |
| `POST` | `/api/v1/transactions/withdraw` | `CUSTOMER`, `ADMIN` | `{ accountId, amountMinor, currency }` (Overdraft guarded; Debits liability, Credits Bank Cash Asset) |
| `POST` | `/api/v1/transactions/transfer` | `CUSTOMER`, `ADMIN` | `{ sourceAccountId, destinationAccountNumber, amountMinor, currency }` |
| `GET` | `/api/v1/transactions/me` | `CUSTOMER`, `ADMIN` | List caller's transactions |
| `GET` | `/api/v1/transactions/account/{accountId}` | `CUSTOMER`, `ADMIN` | List transactions for a specific owned account |
| `GET` | `/api/v1/transactions/me/paged` | `CUSTOMER`, `ADMIN` | Paginated + filtered query (`accountId`, `type`, `status`, `from`, `to`, `search`, `page`, `size`) → `PagedResponse<TransactionResponse>` |
| `GET` | `/api/v1/transactions/me/summary` | `CUSTOMER`, `ADMIN` | Customer portfolio balance, transaction counts, and monthly inflow/outflow buckets |

---

## 5. Double-Entry Ledger Query (`/api/v1/ledger`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/api/v1/ledger/accounts/{accountId}/balance` | `CUSTOMER`, `ADMIN`, `AUDITOR` | Real-time ledger-derived credit/debit totals and balance |
| `GET` | `/api/v1/ledger/transactions/{transactionId}/entries` | `CUSTOMER`, `ADMIN`, `AUDITOR` | Balanced debit/credit journal rows for a transaction |

---

## 6. Admin Operations Console (`/api/v1/admin/*`) — `ADMIN` Role Only

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/admin/users` | Paginated user directory (`role`, `search`, `page`, `size`) |
| `GET` | `/api/v1/admin/users/{userId}` | Inspect user profile & associated accounts (no password hashes) |
| `POST` | `/api/v1/admin/users/provision` | `{ name, email, role ('ADMIN'|'AUDITOR'), temporaryPassword?, generateInvitationToken }` |
| `PATCH` | `/api/v1/admin/users/{userId}/role` | Update user role with mandatory `reason` (prevents self-demotion) |
| `PATCH` | `/api/v1/admin/users/{userId}/status` | Update `{ enabled, locked, reason }` with audit log |
| `GET` | `/api/v1/admin/accounts` | List all platform custody accounts |
| `PATCH` | `/api/v1/admin/accounts/{accountId}/status` | Transition account `ACTIVE` / `FROZEN` / `CLOSED` (`CLOSED` requires 0 balance) |
| `GET` | `/api/v1/admin/ledger/reconcile` | Double-entry global reconciliation report (`?currency=INR`) |
| `GET` | `/api/v1/admin/ledger/liabilities` | Customer liability accounts breakdown |
| `GET` | `/api/v1/admin/ledger/totals` | Aggregate debit/credit totals |
| `GET` | `/api/v1/admin/ledger/accounts` | All chart-of-accounts entries with derived balances (`AdminLedgerAccountResponse[]`) |
| `GET` | `/api/v1/admin/ledger/entries` | Paginated ledger journal explorer (`ledgerAccountId`, `side`, `transactionId`, `page`, `size`) |
| `POST` | `/api/v1/admin/ledger/reversals` | Post immutable compensating REVERSAL entry (`{ originalTransactionId, reason, correctedAmountMinor? }`) |
| `GET` | `/api/v1/admin/transactions` | Full platform transactions list |
| `GET` | `/api/v1/admin/transactions/paged` | Filtered paginated platform transactions (`type`, `status`, `search`, `page`, `size`) |
| `GET` | `/api/v1/admin/analytics` | Executive analytics & SVG chart series (`?currency=INR&days=14`) |
| `GET` | `/api/v1/admin/system-health` | Infrastructure health across PostgreSQL, Redis, Kafka outbox, consumer DLT, audit chain, and API/ZK metrics |

---

## 7. Snapshots, Auditor Workflow & Merkle Sum Trees

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/v1/snapshots/generate` | `ADMIN` | Generate point-in-time liability snapshot at current ledger watermark |
| `GET` | `/api/v1/snapshots` | `ADMIN`, `AUDITOR` | List snapshots (balances masked for Auditors) |
| `GET` | `/api/v1/snapshots/{snapshotId}` | `ADMIN`, `AUDITOR` | Get snapshot details (balances masked for Auditors) |
| `GET` | `/api/v1/snapshots/{snapshotId}/completeness` | `ADMIN`, `AUDITOR` | Population completeness & watermark integrity report |
| `GET` | `/api/v1/auditor/auditors` | `ADMIN` | List available Auditors for snapshot assignment |
| `POST` | `/api/v1/auditor/assignments` | `ADMIN` | Assign an Auditor to a snapshot |
| `GET` | `/api/v1/auditor/assignments/me` | `AUDITOR` | List snapshots assigned to the caller |
| `GET` | `/api/v1/auditor/snapshots/{snapshotId}/reconciliation` | `ADMIN`, `AUDITOR` | Reconciliation report scoped to assigned snapshot |
| `GET` / `POST` | `/api/v1/auditor/snapshots/{snapshotId}/evidence` | `ADMIN`, `AUDITOR` | Read/attach evidence artifacts (`BANK_STATEMENTS`, `RECONCILIATION_REPORT`, etc.) |
| `POST` | `/api/v1/auditor/snapshots/{snapshotId}/review` | `AUDITOR` | Record `{ decision: 'APPROVED'|'REJECTED', findings }` |
| `POST` | `/api/v1/auditor/snapshots/{snapshotId}/eligible-for-proof` | `ADMIN`, `AUDITOR` | Promote approved snapshot to `ELIGIBLE_FOR_PROOF` |
| `POST` | `/api/v1/merkle/snapshots/{snapshotId}/build` | `ADMIN`, `AUDITOR` | Build bottom-up Poseidon Merkle Sum Tree |
| `GET` | `/api/v1/merkle/snapshots/{snapshotId}` | Authenticated | Retrieve Merkle Tree header |
| `GET` | `/api/v1/merkle/snapshots/{snapshotId}/nodes` | `ADMIN`, `AUDITOR` | Retrieve visual node tree (Level 0 leaf `nodeSumMinor` redacted for Auditors) |
| `GET` | `/api/v1/merkle/snapshots/{snapshotId}/accounts/{accountId}/proof` | `CUSTOMER`, `ADMIN`, `AUDITOR` | Retrieve customer Merkle inclusion proof path |
| `POST` | `/api/v1/merkle/verify-proof` | Authenticated | Recompute & verify customer inclusion proof against tree root |
| `POST` | `/api/v1/merkle/snapshots/{snapshotId}/compare-anchor` | `ADMIN`, `AUDITOR` | Recompute & verify Merkle root against WORM external anchor |

---

## 8. Bank Attestations, Anchoring, Audit Trail & ZK Proofs

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` / `GET` | `/api/v1/attestations/keys` | `ADMIN` (POST) / `ADMIN`, `AUDITOR` (GET) | Register or list trusted Ed25519 custodian public keys (`status`, `algorithm`, `replacementKeyId`, `lastUsedAt`) |
| `POST` | `/api/v1/attestations/keys/{keyId}/rotate` | `ADMIN` | Routine rotation: register replacement key and mark predecessor `SUPERSEDED` (preserving historical proof verification within validity window) |
| `POST` | `/api/v1/attestations/keys/{keyId}/revoke` | `ADMIN` | Revoke key and invalidate its active attestations |
| `POST` | `/api/v1/attestations/keys/{keyId}/compromise` | `ADMIN` | Declare key `COMPROMISED` and retroactively revoke all `ACCEPTED` attestations signed by it |
| `POST` | `/api/v1/attestations` | `ADMIN`, `AUDITOR` | Submit Ed25519-signed bank reserve attestation |
| `POST` | `/api/v1/attestations/{attestationId}/revoke` | `ADMIN`, `AUDITOR` | Revoke an individual attestation |
| `GET` | `/api/v1/attestations/snapshot/{snapshotId}` | `ADMIN`, `AUDITOR` | List attestations for snapshot |
| `POST` / `GET` | `/api/v1/anchors/merkle-roots` | `ADMIN`, `AUDITOR` | Create or list external WORM Merkle anchors |
| `POST` / `GET` | `/api/v1/anchors/audit-checkpoints` | `ADMIN`, `AUDITOR` | Create or list hash-chain audit checkpoints |
| `GET` | `/api/v1/audit/events`, `/audit/verify` | `ADMIN`, `AUDITOR` | Inspect immutable hash-chained audit logs and validate chain continuity |
| `POST` | `/api/v1/proofs/snapshots/{snapshotId}/generate` | `ADMIN`, `AUDITOR` | Generate Groth16 BN254 solvency proof synchronously |
| `POST` | `/api/v1/proofs/snapshots/{snapshotId}/generate-async` | `ADMIN`, `AUDITOR` | Queue asynchronous ZK proof job |
| `GET` | `/api/v1/proofs/jobs/{jobId}/status` | Authenticated | Poll async ZK proof generation status |
| `GET` | `/api/v1/proofs/published`, `/proofs/{proofId}`, `/circuits` | Authenticated | Fetch published proofs, details, and registered circuit verification keys |
| `POST` | `/api/v1/proofs/{proofId}/verify`, `/verify-independent` | Authenticated | Run live Groth16 + Ed25519 + anchor + staleness verification |
| `GET` | `/api/v1/proofs/{proofId}/verifications` | `ADMIN`, `AUDITOR` | Fetch historical proof verification audit logs |
