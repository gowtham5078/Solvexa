# VeriLedger — Architecture, Cryptography & Anti-Tampering Specification

## 1. Problem Statement

Fintech and Banking-as-a-Service (BaaS) platforms maintain individual customer balances internally while holding aggregate customer funds in pooled custodial bank accounts. Proving solvency ($A \ge L$, where $A$ is authenticated available bank assets and $L = \sum B_i$ is total customer liabilities) naively exposes sensitive individual customer balances.

VeriLedger resolves this tension by combining:
1. **Authoritative Double-Entry Accounting** with database-enforced immutability and hash-chained audit logs.
2. **Independent Auditor Review & External WORM Anchoring** to defeat privileged database rewrites.
3. **Authenticated Ed25519 Bank Asset Attestations** bound via canonical SHA-256 digests.
4. **Poseidon BN254 Merkle Sum Trees** allowing customers to verify personal inclusion without seeing other accounts.
5. **Groth16 Zero-Knowledge Solvency Proofs** (`solvency.circom`) proving $A \ge L$ and Merkle sum integrity publicly without disclosing $B_i$.

---

## 2. System Architecture

```mermaid
flowchart LR
    UI["React + TypeScript Frontend (:5173)"] --> API["Spring Boot Backend (:8080)"]
    API --> PG[("PostgreSQL 16 (:5432)\nLedger, Snapshots, Proofs, Outbox")]
    API --> REDIS[("Redis 7.x (:6379)\nDashboard Cache, Lua Rate Limits, Proof Jobs")]
    API --> WORM[("External WORM Anchor Store\nAudit Checkpoints & Merkle Roots")]
    API --> K["Apache Kafka KRaft (:9092)"]
    K --> C["Idempotent Audit & Reconciliation Consumers"]
    BANK["Bank Simulator / Custody API (:8090)\nEd25519 Signed Attestations"] --> API
    API --> ZK["zk-engine (:stdin/stdout)\nCircom 2.2.3 + snarkjs Groth16"]
    PROM["Prometheus (:9090)"] --> API
    GRAF["Grafana (:3000)"] --> PROM
```

---

## 3. Database Schema & Migrations (Flyway V1–V14)

| Migration | Scope | Core Tables / Objects |
| --- | --- | --- |
| `V1`–`V2` | Identity, accounts, system ledger | `users`, `accounts`, `ledger_accounts`, `financial_transactions`, `ledger_entries` |
| `V3`–`V4` | Ledger hardening & hash-chained audit | `audit_events`, `audit_chain_head`, PostgreSQL/H2 immutability triggers |
| `V5` | Event-driven outbox & reliability | `outbox_events`, `processed_events`, `consumer_failure_logs` |
| `V6`–`V7` | Reconciliation & snapshots | `ledger_entry_seq`, `financial_snapshots`, `snapshot_balances` + triggers |
| `V8`–`V9` | Auditor workflow & WORM anchoring | `auditor_assignments`, `audit_reviews`, `audit_evidence`, `audit_checkpoints`, `external_anchors` |
| `V10` | Bank asset attestation | `bank_trusted_keys`, `bank_attestations` |
| `V11`–`V12` | Poseidon Merkle Sum Tree | `merkle_trees`, `merkle_nodes`, `merkle_leaves` + immutability triggers |
| `V13`–`V14` | ZK proof engine & versioning | `circuit_versions`, `proof_records`, `proof_verifications` + triggers |

---

## 4. Anti-Tampering Defense Layers & Known Boundary

1. **Before Commitment:**
   - DB triggers reject `UPDATE`/`DELETE` on `ledger_entries`, `audit_events`, `snapshot_balances`, `merkle_nodes`, `merkle_leaves`, `proof_records`, and `proof_verifications`.
   - `audit_events` maintains a sequential SHA-256 hash chain (`H_i = SHA-256(H_{i-1} || canonical_event)`).
   - Population completeness verifies zero orphan ledgers, zero unmapped accounts, zero negative balances, and debits = credits at ledger watermark $W$.
2. **After Commitment:**
   - `audit_checkpoints` and `external_anchors` write receipts externally (`WORM` directory / external store), detecting full-table history rewrites even by a rogue DBA.
   - `POST /api/v1/merkle/snapshots/{id}/compare-anchor` recomputes leaves and nodes from DB storage and checks alignment with external anchors.
3. **Honest Boundary:** Cryptographic hashing and ZK proofs guarantee integrity from the committed snapshot onward; independent auditor review (`UNDER_EXTERNAL_REVIEW` → `APPROVED`) and Ed25519 bank attestations mitigate pre-snapshot source data fabrication.

---

## 5. Cryptography Details

### Poseidon BN254 Merkle Sum Tree (`POSEIDON-BN254-V1`)
- Implemented identically in Java ([PoseidonBn254.java](../backend/src/main/java/com/veriledger/merkle/crypto/PoseidonBn254.java)) using `circomlibjs` round constants (`t = 6`, 5 inputs) and in [solvency.circom](../zk-engine/circuits/solvency.circom).
- Customer leaf hash: `Poseidon(1, uuidToField(snapshotId), uuidToField(accountId), balanceMinor, salt)`
- Empty padding leaf hash: `Poseidon(2, uuidToField(snapshotId), 0, 0, 0)` (padded to depth 4 / 16 leaves minimum)
- Parent node hash: `Poseidon(3, leftHash, leftSum, rightHash, rightSum)`

### Groth16 Solvency Circuit (`SOLVENCY_MST_D4_V1`)
- Compiled with Circom `2.2.3` (`28,901` total constraints, `11,983` non-linear).
- **Public inputs:** `[merkleRoot, totalLiabilitiesMinor, attestedAssetsMinor, snapshotIdField, attestationDigestField]`
- **Public outputs:** `solvent` (`1` iff `attestedAssetsMinor >= totalLiabilitiesMinor` via `GreaterEqThan(62)` and 62-bit range checks preventing field wraparound) and `bindingHash` (`Poseidon(5)` over all 5 public inputs).
- **Verification outcomes:** `VERIFIED_SOLVENT`, `VERIFIED_NOT_SOLVENT`, `INVALID_PROOF`, `MISSING_ATTESTATION`, `STALE_SNAPSHOT`.

---

## 6. Key REST Endpoints

- **Auth & Accounts:** `/api/v1/auth/{register,login,me}`, `/api/v1/accounts/**`
- **Transactions & Ledger:** `/api/v1/transactions/{deposit,withdraw,transfer,me}`, `/api/v1/ledger/accounts/{id}/balance`, `/api/v1/admin/ledger/{reconcile,reverse}`
- **Audit & Anchoring:** `/api/v1/audit/verify`, `/api/v1/anchors/{audit-checkpoints,merkle-roots}`
- **Snapshots & Auditor:** `/api/v1/snapshots/**`, `/api/v1/auditor/{auditors,assignments,snapshots/...}`
- **Bank Attestations:** `/api/v1/attestations/{keys,snapshot/...}`
- **Merkle & ZK Proofs:** `/api/v1/merkle/**`, `/api/v1/proofs/{circuits,published,verify-independent,snapshots/{id}/generate,snapshots/{id}/generate-async,jobs/{jobId}/status,{id}/verify}`
- **Monitoring:** `/api/v1/health`, `/actuator/health`, `/actuator/prometheus`

---

## 7. Milestone 13 — Redis Optimization & Temporary State

PostgreSQL and Apache Kafka remain strictly authoritative for all financial balances, double-entry ledger entries, snapshots, bank attestations, outbox events, and proof records. Redis (`7.x`) serves strictly as a bounded-TTL optimization and ephemeral coordination layer (`REDIS_ENABLED=false` disables Redis cleanly):

1. **Dashboard Caching (30s configurable TTL):**
   - Caches `customerDashboard` (`dashboard:customer:{userId}`, `dashboard:customer:published-proofs`), `adminDashboard` (`dashboard:admin:summary`, `dashboard:admin:accounts`, `dashboard:admin:snapshots:{currency}`), and `auditorDashboard` (`dashboard:auditor:{auditorId}`).
   - `DashboardCacheInvalidator` registers `TransactionSynchronization.afterCommit` hooks so caches are evicted only **after** PostgreSQL commits deposits, withdrawals, transfers, reversals, freezes/closes, snapshots, auditor assignments/reviews, or proof generation.
2. **Atomic Lua API Rate Limiting:**
   - `RedisRateLimiterService` executes an atomic Lua `INCR` + `EXPIRE` + `TTL` script enforcing configurable limits (`RATE_LIMIT_*`) on `/api/v1/auth/login` (`5/60s` per IP), `/api/v1/auth/register` (`5/3600s` per IP), `/api/v1/proofs/snapshots/*/generate(-async)` (`3/600s` per user), and `/api/v1/proofs/{verify-independent,*/verify}` (`30/60s` per IP).
   - Honours `X-Forwarded-For` only when `remoteAddr` is in `RATE_LIMIT_TRUSTED_PROXIES`, returns HTTP `429` + `Retry-After` without exposing Redis key names, and fails open if Redis is unreachable.
3. **Async ZK Proof Job Status (`proof:job:{jobId}`):**
   - `POST /api/v1/proofs/snapshots/{snapshotId}/generate-async` validates proof eligibility synchronously and returns `202 Accepted` while running Groth16 proving on `zkProofJobExecutor`, updating `QUEUED → PROCESSING → COMPLETED/FAILED` in Redis with configurable TTL (`ZK_JOB_TTL_SECONDS=3600`).
   - `GET /api/v1/proofs/jobs/{jobId}/status` enforces owner/`ADMIN`/`AUDITOR` authorization (`403 Forbidden` across unauthorized customers; `404` when expired/missing).
