# Solvexa Platform Architecture

## 1. Overview

**Solvexa** (formerly VeriLedger) is a privacy-preserving financial custody and cryptographic solvency verification platform. It combines an immutable double-entry PostgreSQL ledger, Poseidon Merkle Sum Trees, Ed25519 bank reserve attestations, and Groth16 BN254 zero-knowledge proofs to allow platform operators, customers, and independent external auditors to verify that **Verified Assets >= Customer Liabilities** without exposing individual customer balances to third parties.

---

## 2. High-Level System Architecture

```mermaid
flowchart LR
  UI["React + TypeScript SPA\n(Vite :5173)"] -->|HTTPS / REST + JWT| API["Spring Boot 3.5 API\n(Java 21 :8080)"]

  subgraph Security & Optimization
    API --> JWT["JwtAuthenticationFilter\n(JTI Revocation + Enabled/Locked)"]
    API --> RL["ApiRateLimitFilter\n(Redis Sliding Window)"]
    API <--> REDIS["Redis 7.4\n(Dashboard Cache, ZK Jobs,\nJWT Revocation, Rate Limits)"]
  end

  subgraph System of Record
    API --> PG["PostgreSQL 16.8\n(Flyway V1-V18 + Immutability Triggers)"]
    PG -->|Transactional Outbox + Leases| KAFKA["Apache Kafka 3.9 KRaft\n(tx, ledger, audit + .DLT)"]
  end

  subgraph Cryptographic Engines
    API -->|Subprocess JSON-RPC| ZK["zk-engine (Node.js + circomlibjs + snarkjs)\nPoseidon MST + Groth16 Prover/Verifier"]
    API <-->|Ed25519 Signed Reserves| BANK["bank-simulator (:8090)\nCustodian Asset Signer"]
  end

  API -->|"/actuator/prometheus"| PROM["Prometheus + Grafana"]
```

---

## 3. Core Architectural Invariants

1. **PostgreSQL as Single Source of Truth**:
   - Account balances are never stored as mutable balance columns on operational tables; they are derived from immutable `ledger_entries` rows (`SUM(CREDIT) - SUM(DEBIT)` for liability accounts).
   - PostgreSQL database triggers enforce append-only immutability on `ledger_entries`, `audit_events`, `financial_snapshots`, `merkle_nodes`, and `proof_records`.
   - Flyway migrations `V1` through `V15` govern schema evolution deterministically.

2. **Redis as Non-Authoritative Optimization & Session Security Layer**:
   - **JWT Revocation**: `TokenRevocationService` stores revoked JWT `jti` claims until natural token expiry (`auth:revoked:<jti>`).
   - **Dashboard Summary Caching**: Short-TTL cached summaries for customer/admin read paths, explicitly invalidated on transactional/snapshot/review mutations (`DashboardCacheInvalidator`).
   - **Rate Limiting**: `ApiRateLimitFilter` enforces per-IP and per-principal limits with `Retry-After` and `X-RateLimit-*` response headers.
   - **Async Proof Job Coordination**: Stores queued/processing ZK job progress cleanly while database `proof_records` persists final verifiable cryptographic artifacts.
   - **Jackson Serialization Hardening**: `RedisConfig` restricts polymorphic JSON deserialization via `BasicPolymorphicTypeValidator` to `com.veriledger.`, `java.util.`, `java.time.`, and `java.math.`.

3. **Zero-Knowledge Privacy Model**:
   - **Customers** authenticate into `/dashboard` to view only their own accounts, balances, statements, and generate/verify personal Merkle inclusion proofs (`/api/v1/merkle/snapshots/{snapshotId}/accounts/{accountId}/proof`).
   - **Auditors** operate strictly read-only inside `/auditor`: individual customer account balances are stripped from `SnapshotResponse` and `Level 0` leaf `nodeSumMinor` values are redacted in `GET /api/v1/merkle/snapshots/{snapshotId}/nodes` while preserving aggregate root sums, completeness reports, WORM anchors, Ed25519 bank attestations, and Groth16 proofs.
   - **Administrators** govern user provisioning, account freezes/closures, ledger reversals, snapshot generation, auditor assignments, key registration/revocation, and system telemetry inside `/admin`.

4. **Controlled Identity & Role Onboarding**:
   - `POST /api/v1/auth/register` always creates `CUSTOMER` accounts; public role escalation is rejected.
   - `AdminBootstrapInitializer` seeds the initial operator strictly via `ADMIN_BOOTSTRAP_*` configuration when no admin exists yet.
   - `POST /api/v1/admin/users/provision` creates `ADMIN` or `AUDITOR` staff via either a SHA-256-hashed one-time invitation token (`staff_invitations` consumed via `POST /api/v1/auth/activate`) or a temporary password flagging `mustChangePassword = true`.
