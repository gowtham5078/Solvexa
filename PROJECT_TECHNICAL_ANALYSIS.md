# Comprehensive Software Project Analysis & Technical Documentation: VeriLedger

**Repository Root Analyzed:** `D:\FINTECH\Solvexa-main\Solvexa-main`  
**Audit Scope:** Full static codebase inspection across `backend/`, `frontend/`, `zk-engine/`, `bank-simulator/`, `monitoring/`, `docs/`, database migrations/triggers, Docker/Compose definitions, and all test suites (plus `D:\FINTECH\` root workspace inventory containing standalone PDFs `dfghjk.pdf`, `final.pdf`, `report.pdf` outside the application codebase).  
**Important Secret Hygiene Note:** Actual credentials, JWT secrets, and Redis/DB passwords are omitted from this report and referenced strictly by configuration key names.

---

## 1. Executive Summary

**VeriLedger** is a privacy-preserving financial solvency verification platform engineered for fintechs and Banking-as-a-Service (BaaS) custodial architectures. Its core objective is to cryptographically prove that authenticated pooled custodial bank reserves cover total internal customer liabilities ($A \ge L$, where $L = \sum B_i$) **without exposing individual customer account balances**.

Across 13 implemented milestones, the system integrates:
- An authoritative double-entry Spring Boot (`3.5.0`) + Java `21` ledger backed by **PostgreSQL `16.8`** with Flyway-managed schema migrations (`V1`–`V14`) and PL/pgSQL immutability triggers.
- Event-driven outbox streaming over **Apache Kafka `3.9.0` (KRaft)**.
- Separation-of-duties workflows involving independent external auditors, out-of-band WORM receipt anchoring, and **Ed25519** custody bank attestations (`bank-simulator`).
- Bit-aligned **Poseidon BN254 Merkle Sum Trees** and **Groth16 zero-knowledge proofs** (`Circom 2.2.3` + `snarkjs`) capable of verifying solvency (`VERIFIED_SOLVENT`) or insolvency (`VERIFIED_NOT_SOLVENT`) without leaking customer balances.
- **Redis `7.4.11`** providing dashboard caching, atomic Lua API rate limiting, and asynchronous proof job state tracking (`proof:job:{jobId}`).
- A **React `19` + TypeScript + Vite** frontend with role-isolated dashboards, plus **Prometheus / Grafana** monitoring definitions and multi-stage **Docker Compose** orchestration.

### Engineering & Production Readiness Snapshot
While the domain cryptography, double-entry integrity invariants, and modular separation are unusually strong for a self-contained platform, a rigorous code and security audit uncovered **critical and high-priority production blockers** that prevent immediate live deployment without hardening:
1. **Unrestricted Jackson Polymorphic Deserialization in Redis (`RedisConfig.java:150-153`):** `AllowIfBaseType(Object.class)` with `DefaultTyping.EVERYTHING` enables deserialization gadget/RCE attacks if Redis is ever tampered with.
2. **Hardcoded Circuit Leaf Limit (`ZkProofServiceImpl.java:649-654` vs `MerkleSumTreeServiceImpl.java:43`):** The compiled Groth16 circuit (`SOLVENCY_MST_D4_V1`) accepts at most **16 padded leaves** (depth `4`), whereas `MerkleSumTreeServiceImpl` dynamically expands beyond `16` (`32`, `64`, etc.), causing proof generation to fail once active accounts exceed `16`.
3. **Revoked Bank Key Bypass (`ZkProofServiceImpl.java:415-434`):** Revoking a compromised `BankTrustedKey` does not retroactively revoke prior `ACCEPTED` `BankAttestation` records, and proof verification never checks `BankTrustedKey.isRevoked()`.
4. **PostgreSQL Execution Gaps & Read-Only Mutator Bug (`ZkProofServiceImpl.java:112` -> `AnchoringServiceImpl.java:268`):** Calling `@Transactional(readOnly = true)` `validateProofGenerationEligibility()` invokes `@Transactional` `verifySnapshotMerkleAnchor()` which mutates `ExternalAnchor`, which will fail with a read-only SQL error on PostgreSQL despite succeeding under H2 test defaults (`H2` is used in 100% of backend automated tests; PL/pgSQL triggers are untested by CI).
5. **Authentication & Transport Gaps:** Absence of JWT revocation/refresh/logout, `localStorage` token storage without CSP headers, unauthenticated `bank-simulator` (`:8090`), and unthrottled financial endpoints.

---

## 2. Project Overview

### 2.1 Problem Statement
Fintech and BaaS platforms track individual customer deposits in an internal database while holding aggregate customer funds in pooled omnibus bank accounts. Customers and regulators demand continuous proof that liabilities do not exceed real bank reserves, yet publishing account ledgers violates user privacy and competitive confidentiality, while self-attested SQL balance totals can be fabricated by malicious operators or rogue DBAs.

### 2.2 What VeriLedger Does
VeriLedger enforces a layered integrity pipeline:
1. Records deposits, withdrawals, transfers, and reversals using strict integer minor-unit double-entry bookkeeping backed by immutable ledger/audit triggers and a SHA-256 audit hash chain.
2. Freezes reconciled ledger state at a monotonic sequence watermark (`financial_snapshots`), requiring an independent external `AUDITOR` to inspect population completeness and approve the snapshot before proof generation.
3. Anchors audit checkpoints and approved Merkle roots out-of-band to a WORM store (`LocalWormExternalAnchorClient`), catching post-hoc DBA table rewrites.
4. Verifies Ed25519-signed asset reserve attestations from a custodial bank (`bank-simulator`).
5. Builds a Poseidon BN254 Merkle Sum Tree enabling customers to self-verify inclusion without seeing neighbor balances, and generates a Groth16 zero-knowledge proof attesting $A \ge L$ publicly.

### 2.3 Primary Users & Use Cases
| Role | Primary Capabilities & Use Cases |
| --- | --- |
| **`CUSTOMER`** | Register, log in, open INR accounts, deposit/withdraw/transfer funds with idempotency, inspect ledger-derived balances & transactions, view published solvency proofs, and verify personal account inclusion in the Merkle Sum Tree. |
| **`ADMIN`** | Manage/view all accounts and transactions, execute global double-entry reconciliation, perform compensating transaction reversals, generate watermark snapshots, assign snapshots to auditors, register/revoke trusted bank keys, build Merkle trees, trigger sync/async ZK proofs, and anchor checkpoints. |
| **`AUDITOR`** | View assigned snapshots (without browsing individual customer balance tables), verify population completeness, attach completeness evidence digests, submit immutable `APPROVED`/`REJECTED` reviews, promote snapshots to `ELIGIBLE_FOR_PROOF`, anchor Merkle roots, submit bank attestations, and verify proofs. |
| **External Systems** | Custodial bank signer (`bank-simulator`) issuing signed Ed25519 reserve attestations; external WORM receipt store; Prometheus scraper & Grafana dashboards. |

### 2.4 Major Functional Modules
- **`identity`**: Registration, login, BCrypt password hashing, JWT issuance/validation, RBAC (`User`, `Role`).
- **`account`**: User/admin account creation (`VL...` numbers), ownership enforcement, paired `LedgerAccount` provisioning.
- **`transaction`**: Idempotent `DEPOSIT`, `WITHDRAWAL`, `TRANSFER` orchestration with pessimistic balance locking and `REQUIRES_NEW` rejection auditing.
- **`ledger`**: Double-entry journal engine, derived balance computation, global trial-balance reconciliation, compensating `REVERSAL` + correction flow.
- **`audit`**: Sequential SHA-256 hash-chained `audit_events` (`audit_chain_head` lock) and background chain integrity verification.
- **`events`**: Transactional `outbox_events`, scheduled Kafka publisher, idempotent `processed_events`, retry/DLT failure logging.
- **`snapshot`**: Watermark `financial_snapshots`, population completeness checks, immutable `snapshot_balances`.
- **`auditor`**: Assignment, evidence attachment, immutable review decisioning, and proof-eligibility promotion.
- **`anchoring`**: External WORM checkpointing of audit chains and Merkle roots plus tamper verification.
- **`attestation`**: Ed25519 key lifecycle and canonical signed bank reserve attestation verification.
- **`merkle`**: Circom-aligned BN254 Poseidon Merkle Sum Tree construction, inclusion proofs, and anchor reconciliation.
- **`proof`**: Circom/snarkjs Groth16 proof generation/verification (sync & async coordinator), circuit registry, verification logs.
- **`redis`**: Connection/cache configuration, post-commit cache invalidation, Lua script rate-limiter, ephemeral proof job store.

---

## 3. Complete Technology Stack

| Category | Technology | Version / Config | Role & Why Used | Implementation Location | Interaction & Active Status |
| --- | --- | --- | --- | --- | --- |
| **Programming Languages** | **Java 21** | JDK 21 (`release=21`) | Core backend, cryptography, domain logic, tests | `backend/src/**` | **Actively implemented** |
| | **TypeScript / JSX** | `5.8.3` (`strict: true`) | Type-safe React UI & API client | `frontend/src/**` | **Actively implemented** |
| | **Circom** | `pragma circom 2.0.0` (compiled `2.2.3`) | Arithmetic constraint circuit for solvency proof | `zk-engine/circuits/solvency.circom` | **Actively implemented** |
| | **JavaScript (ESM)** | Node `22+` / `24` | `zk-engine` CLI runner & `bank-simulator` | `zk-engine/`, `bank-simulator/` | **Actively implemented** |
| | **SQL / PL/pgSQL & Lua** | PostgreSQL SQL, Redis Lua | Migrations/triggers (`V1`–`V14`); atomic rate-limit script | `db/migration/`, `db/triggers/`, `RedisRateLimiterService.java` | **Actively implemented** (PL/pgSQL untested by CI) |
| **Backend Frameworks** | **Spring Boot** | `3.5.0` | DI, Web MVC, Actuator, Scheduling, Config | `backend/pom.xml`, `VeriLedgerApplication.java` | **Actively implemented** |
| | **Spring Data JPA / Hibernate** | Boot `3.5.0` | ORM, pessimistic locks, `@EntityGraph`, JPQL aggregations | `*Repository.java`, `*Entity` | **Actively implemented** |
| | **Spring Validation** | Bean Validation (Jakarta) | Request DTO annotation validation | `*Request.java` DTOs | **Actively implemented** |
| **Frontend Frameworks** | **React & React Router** | `react ^19.1.0`, `react-router-dom ^7.6.0` | Component UI & role-protected SPA routing | `frontend/src/pages/**`, `AppRouter.tsx` | **Actively implemented** |
| | **Axios** | `^1.9.0` | HTTP client with JWT & `401` interceptors | `frontend/src/services/api.ts` | **Actively implemented** |
| **Databases & Migrations** | **PostgreSQL & Flyway** | PG `16.8` / `16-alpine`; Flyway Core/PG | Authoritative RDBMS + versioned DDL & trigger scripts | `db/migration/V1..V13`, `db/triggers/postgresql/` | **Actively implemented** (runtime live) |
| | **H2 Database** | Test scope (`MODE=PostgreSQL`) | Fast isolated Spring integration testing with Java triggers | `application-test.yml`, `ledger/db/H2*Trigger.java` | **Actively implemented** (test-only) |
| **Caching & Ephemeral State** | **Redis & Spring Data Redis (Lettuce)** | Redis `7.4.11` / `7-alpine`; `spring-boot-starter-data-redis` | Dashboard caching (`30s`), Lua rate limits, `proof:job:{jobId}` | `com.veriledger.redis.*`, `docker-compose.yml` | **Actively implemented** (`REDIS_ENABLED` toggleable) |
| **Auth & Authorization** | **Spring Security + JJWT + BCrypt** | `jjwt 0.12.6`, BCrypt(10) | Stateless JWT Bearer filter & `@PreAuthorize` RBAC | `SecurityConfig.java`, `JwtService.java`, `JwtAuthenticationFilter.java` | **Actively implemented** |
| **Cryptography Tooling** | **snarkjs, circomlib, circomlibjs** | `snarkjs ^0.7.5`, `circomlib ^2.0.5`, `circomlibjs ^0.1.7` | Groth16 setup/proving/verifying, Poseidon BN254 alignment | `zk-engine/scripts/*.mjs`, `PoseidonBn254.java`, `Ed25519AttestationCrypto.java` | **Actively implemented** |
| **Messaging & Streaming** | **Apache Kafka KRaft & `spring-kafka`** | `3.9.0` | Outbox relay, async audit/reconciliation consumers, DLT | `com.veriledger.events.*`, `docker-compose.yml` | **Partially active** (`audit-events`, `transaction-events`, `.DLT` consumed; 5 other topics write-only) |
| **Testing Frameworks** | **JUnit 5, Mockito, MockMvc, EmbeddedKafka** | Boot Test `3.5.0` | Backend unit & integration tests (40 `@Test`s) | `backend/src/test/java/**` | **Actively implemented** |
| | **Vitest, Testing Library, jsdom, `node:test`** | Vitest `5.1.2`, TLR `^16.3.3` | Frontend component/util tests (4) & Node module tests (4) | `frontend/src/test/`, `zk-engine/test/`, `bank-simulator/test/` | **Actively implemented** |
| **Build Tools** | **Apache Maven, Vite, tsc, npm** | Maven `3.9.9` Docker, Vite `6.3.5` (CLI `6.4.6`) | Build, dependency management, bundling | `pom.xml`, `package.json`, `vite.config.ts` | **Actively implemented** |
| **DevOps, Cloud & Infra** | **Docker, Docker Compose, Nginx** | `nginx:1.27-alpine`, Temurin 21, Node 22 | Multi-stage containerization & static SPA serving | `docker-compose.yml`, `*/Dockerfile`, `frontend/nginx.conf` | **Configured in repo** (not executed via Docker engine locally; native runtime used instead; zero cloud IaC) |
| | **CI/CD (GitHub Actions / Pipelines)** | None | Automated build/test/security checks | *Missing* (`.github/workflows` absent) | **Not implemented** |
| **Monitoring & Observability** | **Spring Actuator, Micrometer Prometheus, Grafana, Kafka UI** | Prom/Grafana (`latest`), `micrometer-registry-prometheus` | JVM/HTTP/DB metrics + custom `veriledger.*` timers/counters & dashboards | `HealthController.java`, `VeriLedgerMetrics.java`, `monitoring/` | **Implemented on backend & provisioned configs** (Prometheus histogram config incomplete; Kafka UI/Prom/Grafana container-only) |
| **External APIs & Integrations** | **Node.js Bank Simulator & Local WORM Client** | `:8090`, filesystem dir | Ed25519 reserve attestation signing & external receipt WORM storage | `bank-simulator/src/server.mjs`, `LocalWormExternalAnchorClient.java` | **Actively implemented** (manual fetch/paste or API calls between Bank Sim and Auditor/Admin; no backend HTTP client calling `:8090` directly) |

> **Important Integration Clarification:** There is **no direct HTTP client** inside `backend/` calling `bank-simulator` (`:8090`). Instead, `bank-simulator` exposes `/api/bank/keys` and `/api/bank/attestations` over HTTP for operators/scripts/simulators to obtain Ed25519 keys and signed attestation payloads and submit them into `POST /api/v1/attestations/keys` and `POST /api/v1/attestations`.

---

## 4. Architecture Analysis

### 4.1 Architectural Pattern
VeriLedger follows a **Modular Monolith** backend architecture (`com.veriledger.<domain>` packages cleanly partitioned into `controller`, `service`, `repository`, `entity`, `dto`) integrated with:
- A decoupled **Single-Page Application (SPA)** in React + TypeScript.
- Two specialized **Node.js companion runtimes**: a CLI subprocess (`zk-engine` spawned over `stdin`/`stdout` by `NodeZkEngineClient`) and a standalone custody signing daemon (`bank-simulator`).
- Event-driven asynchronous dispatch via the **Transactional Outbox** pattern to Kafka.
- A side-aside **Redis caching, Lua rate-limiting, and ephemeral job state** layer.

### 4.2 Layers & Communication Flow
1. **Ingress & Security Middleware (`com.veriledger.config`, `identity.security`, `redis`):** Requests traverse CORS (`WebConfig`), `JwtAuthenticationFilter` (validating Bearer JWT + reloading fresh `UserPrincipal` from DB), `ApiRateLimitFilter` (applying Redis Lua throttling by IP or authenticated user ID), and Spring Security authorization checks (`SecurityConfig` URL matchers + `@PreAuthorize`).
2. **Presentation Layer (`*Controller`):** Validates DTOs (`@Valid`), extracts `@AuthenticationPrincipal UserPrincipal` and headers (`Idempotency-Key`), delegates strictly to service interfaces, and returns standardized `ApiResponse<T>`. Failures are mapped by `GlobalExceptionHandler` to `ApiError`.
3. **Business Logic & Cryptographic Layer (`*ServiceImpl`, `PoseidonBn254`, `Ed25519AttestationCrypto`, `NodeZkEngineClient`):** Orchestrates domain rules, transactional locking, double-entry validation, Merkle tree construction, and external subprocess proving.
4. **Persistence & Event Layer (`*Repository`, PostgreSQL, `OutboxService`, `LocalWormExternalAnchorClient`, `Redis*`):** Executes parameterized JPQL/SQL writes, writes atomic outbox records, persists WORM receipts on filesystem, and triggers post-commit Redis cache evictions (`DashboardCacheInvalidator`).

### 4.3 Design Patterns Applied
- **Transactional Outbox & Idempotent Consumer:** `OutboxServiceImpl` (`Propagation.MANDATORY`) + `OutboxPublisher` + `IdempotentEventProcessor` (`ProcessedEvent`).
- **Idempotent Command Replay:** `TransactionServiceImpl` + `LedgerServiceImpl` deduplicate via `Idempotency-Key` + DB unique index + conflict verification (`409`).
- **Derived-Balance Double-Entry Accounting & Compensating Reversals:** Balances computed as credits minus debits; updates blocked via triggers; corrections applied exclusively as compensating entries.
- **Port / Adapter (`ExternalAnchorClient`, `ZkEngineClient`):** Interfaces decouple domain services from `LocalWormExternalAnchorClient` and `NodeZkEngineClient`.
- **Fail-Open Cache & Rate Limiter Degradation:** `RedisConfig.errorHandler()`, `RedisRateLimiterService`, and `RedisProofJobService` prevent Redis outages from taking down API routes (with trade-offs analyzed in Section 8).
- **Post-Commit Cache Eviction:** `TransactionSynchronizationManager.afterCommit()` prevents stale cache re-population or premature eviction before DB rollback.

### 4.4 Mermaid Architecture Diagram

```mermaid
flowchart LR
    subgraph Client["Frontend & External Actors"]
        SPA["React 19 + Vite SPA (:5173)\nAxios JWT Client + ProtectedRoutes"]
        BANK["Bank Custody Simulator (:8090)\nNode.js Ed25519 Key & Payload Signer"]
    end

    subgraph Backend["Spring Boot 3.5 Modular Monolith (:8080)"]
        direction TB
        SEC["Security & Rate Limit Filters\nCORS -> JwtAuthenticationFilter -> ApiRateLimitFilter"]
        CTRL["REST Controllers (/api/v1/* & /actuator/*)"]
        DOM["Domain Services\nidentity | account | transaction | ledger | audit\nsnapshot | auditor | anchoring | attestation | merkle | proof"]
        OUT["OutboxPublisher (@Scheduled) &\nKafka Consumers (Audit, Recon, DLT)"]
        ZKC["NodeZkEngineClient &\nZkProofJobCoordinator (Executor Pool)"]
    end

    subgraph DataAndCrypto["Persistence, Messaging, Cache & Proving"]
        PG[("PostgreSQL 16.8 (:5432)\n25 Tables, Flyway V1-V14, Triggers")]
        REDIS[("Redis 7.4.11 (:6379)\nDashboard Cache (30s) | Lua Limits | proof:job:{id}")]
        KAFKA["Apache Kafka 3.9 KRaft (:9092)\n7 Domain Topics + 3 DLT Topics"]
        WORM[("Local WORM Store\nJSON Receipts (CREATE_NEW)")]
        ZK["zk-engine (Node.js + Circom 2.2.3 + snarkjs)\nsolvency.circom Groth16 BN254"]
    end

    subgraph Obs["Observability"]
        PROM["Prometheus (:9090)\nScrape /actuator/prometheus"]
        GRAF["Grafana (:3000)\nveriledger-overview Dashboard"]
    end

    SPA -->|"REST + Bearer JWT"| SEC --> CTRL --> DOM
    DOM -->|"JPA / Pessimistic Locks"| PG
    DOM <-->|"Cache / Post-Commit Evict / Jobs"| REDIS
    SEC -.->|"Atomic Lua INCR+EXPIRE"| REDIS
    DOM -->|"tx atomic insert"| PG
    OUT -->|"poll PENDING"| PG
    OUT -->|"KafkaTemplate"| KAFKA --> OUT
    DOM <-->|"Write/Verify Receipts"| WORM
    DOM --> ZKC -->|"stdin/stdout JSON"| ZK
    BANK -.->|"Ed25519 Signed Attestation JSON\n(submitted by Operator/Auditor)"| CTRL
    PROM -->|"HTTP GET /actuator/prometheus"| SEC
    GRAF --> PROM
```

---

## 5. Complete Backend Analysis

| Package (`com.veriledger.*`) | Primary Classes & Interfaces | Core Responsibility & Key Mechanics | Notable Bugs / Edge Findings |
| --- | --- | --- | --- |
| **`common`** | `HealthController`, `ApiResponse`, `ApiError`, `BusinessException`, `ResourceNotFoundException`, `GlobalExceptionHandler`, `VeriLedgerMetrics` | Standard API envelope, `/api/v1/health` (reporting `"milestone": "13"` + Redis ping `"UP"/"DOWN"/"DISABLED"`), Micrometer timers/counters, centralized error advice. | `GlobalExceptionHandler` lacks handlers for `IllegalStateException`, `DataIntegrityViolationException`, `NoResourceFoundException`, `HttpRequestMethodNotSupportedException` (return `500`), and echoes `BusinessException.getMessage()` (which from `NodeZkEngineClient` exposes `stderr`/OS paths). |
| **`config`** | `SecurityConfig`, `WebConfig` | Configures stateless JWT security, disables servlet auto-registration of `ApiRateLimitFilter` (`FilterRegistrationBean.setEnabled(false)`), enforces route RBAC and CORS (`allowedMethods`, `allowedHeaders`, `allowCredentials=true`). | `/actuator/prometheus` & `/actuator/health` are `permitAll()`. `WebConfig` does not include `exposedHeaders` (`Retry-After`, `X-RateLimit-*`). |
| **`identity`** | `AuthController`, `AuthServiceImpl`, `JwtService`, `JwtAuthenticationFilter`, `CustomUserDetailsService`, `UserPrincipal`, `User`, `Role` | User registration (`Role.CUSTOMER`), login (`BCrypt`), token issuance/validation (`>=32` byte secret enforced at startup), DB user re-fetch per request. | No JWT blocklist/revocation/refresh, no account enable/lock flags, no password complexity beyond length `8..72`, missing dummy BCrypt verify on unknown email (minor timing diff). |
| **`account`** | `AccountController`, `AdminAccountController`, `AccountServiceImpl`, `Account`, `AccountStatus`, `AccountRepository` | Creates `INR` accounts (`VL` + 12 random digits) paired 1:1 with `CUSTOMER_DEPOSIT_LIABILITY` `LedgerAccount`, lists user/admin accounts (`@Cacheable` with `ArrayList`). | Hardcoded `SUPPORTED_CURRENCIES = {"INR"}`; no account freeze/close admin API endpoints; `getAccountsForUser` / `getAllAccounts` lack pagination. |
| **`transaction`** | `TransactionController`, `AdminTransactionController`, `TransactionServiceImpl`, `FinancialTransaction`, `TransactionRepository` | Executes idempotent `DEPOSIT`, `WITHDRAWAL`, `TRANSFER` inside `TransactionTemplate`; locks `LedgerAccount`s ordered by `UUID ASC` (`PESSIMISTIC_WRITE`) to prevent deadlocks; logs rejected insufficient-fund attempts via `REQUIRES_NEW`. | `idempotency_key` unique globally across all users (cross-user `409` leakage); `lookupMatchingReplay` executes twice on normal calls; `FinancialTransaction.@PreUpdate` checks `this.status == COMPLETED` after mutation (bypassable if status changed to `FAILED`); `get*Transactions` unpaginated. |
| **`ledger`** | `LedgerController`, `AdminLedgerController`, `LedgerServiceImpl`, `LedgerAccount`, `LedgerEntry`, `JournalLine` | Enforces balanced double-entry postings (`postJournal` `MANDATORY`), derives balances dynamically, assigns `ledger_entry_seq`, reconciles global assets vs liabilities (`reconcile`), executes atomic compensating `REVERSAL` + optional correction (`reverseTransaction`). | `reconcile` `@Cacheable` key `'dashboard:admin:summary'` ignores `currency` parameter; `getCustomerLiabilities` has `3N+1` queries; `postJournal` issues `NEXTVAL` once per line in a loop; duplicates `mapTransaction` & idempotency logic with `TransactionServiceImpl`; `rejectEntryUpdate/Deletion` are dead code; `reverseTransaction` doesn't validate active/frozen status before reversing. |
| **`audit`** | `AuditController`, `AuditServiceImpl`, `AuditChainVerificationScheduler`, `AuditEvent`, `AuditChainHead` | Maintains tamper-evident SHA-256 chain serialized via `PESSIMISTIC_WRITE` lock on singleton `audit_chain_head(id=1)`; verifies chain integrity on demand (`/audit/verify`) and via `@Scheduled` (every `300s`). | **Global scalability bottleneck**: every write in the system locks single `audit_chain_head` row; `verifyHashChain()` and `getAllAuditEvents()` load entire table unpaginated into RAM; `escapeJson` misses ASCII control chars `<0x20` other than `\n,\r,\t`; truncating timestamps to millis is a Postgres/H2 workaround. |
| **`events`** | `OutboxServiceImpl`, `OutboxPublisher`, `KafkaTopicConfig`, `KafkaConsumerConfig`, `IdempotentEventProcessor`, `AuditEventConsumer`, `ReconciliationEventConsumer`, `DeadLetterConsumer` | Atomic `PENDING` outbox persistence; `@Scheduled` batch relay (`batchSize=50`, `maxRetries=5`, exp backoff); Kafka topic setup; DLT recovery & idempotent consumer deduplication. | `OutboxPublisher` holds DB `PESSIMISTIC_WRITE` locks (without `SKIP LOCKED`) across blocking 10s-timeout `kafkaTemplate.send().get()`; `IdempotentEventProcessor` catches `DataIntegrityViolationException` inside `@Transactional` (marks TX rollback-only on PostgreSQL); consumer failure logged twice (`KafkaConsumerConfig` + `DeadLetterConsumer`); 5 of 7 topics have zero consumers; `AuditEventConsumer` is log-only placeholder. |
| **`snapshot`** | `SnapshotController`, `SnapshotServiceImpl`, `FinancialSnapshot`, `SnapshotBalance` | Generates watermarked snapshots (`findMaxCompletedLedgerSequence`), verifies 1:1 registry mapping / zero negative balances / global debits==credits, emits 3 baseline `AuditEvidence` records, evicts admin cache. | `2N` queries inside `registryAccounts` loop (`SnapshotServiceImpl.java:174-178`); watermark query can miss lower-sequence in-flight Postgres commits under `READ COMMITTED`; `FinancialSnapshot` entity fields miss `updatable = false`. |
| **`auditor`** | `AuditorController`, `AuditorWorkflowServiceImpl`, `AuditorAssignment`, `AuditReview`, `AuditEvidence` | Assigns reconciled snapshots to auditors, validates completeness & evidence attachments, transitions immutable review decisions (`APPROVED`/`REJECTED`) and `ELIGIBLE_FOR_PROOF` promotion. | `promoteToEligibleForProof` fails to verify assigned auditor (`AuditorWorkflowServiceImpl.java:321`) and passes `null` to `evictAuditorDashboardAfterCommit(null)`, leaving auditor caches stale; `getAssignmentsForAuditor` has `N+1` snapshot fetch (`lines 153-160`); `attachBaselineCompletenessEvidence` is dead duplicate code (`lines 365-415`); `AssignmentStatus.IN_REVIEW` is unused. |
| **`anchoring`** | `AnchoringController`, `AnchoringServiceImpl`, `LocalWormExternalAnchorClient`, `AuditCheckpoint`, `ExternalAnchor` | Writes external WORM JSON receipts (`CREATE_NEW`) for latest audit chain checkpoint and approved snapshot Merkle roots; verifies external digests against DB records. | **Non-atomic FS write before DB commit** (`AnchoringServiceImpl.java:82-99, 221-245`): rollback leaves permanent `.json` file causing `FileAlreadyExistsException` on retries; non-atomic `count()+1` checkpoint code; path `app.anchoring.store-dir` defaults to developer Windows path (`application.yml:79`). |
| **`attestation`** | `BankAttestationController`, `BankAttestationServiceImpl`, `Ed25519AttestationCrypto`, `BankTrustedKey`, `BankAttestation` | Registers/revokes bank Ed25519 SPKI keys; verifies signatures, scope, freshness window, and digest replay; persists `REJECTED` records via `REQUIRES_NEW` before throwing `422`. | Concurrent attestation submissions lack pessimistic locking or DB partial unique index (can leave two `ACCEPTED` rows); revoking `BankTrustedKey` does not revoke prior `ACCEPTED` attestations. |
| **`merkle`** | `MerkleTreeController`, `MerkleSumTreeServiceImpl`, `PoseidonBn254`, `MerkleTree`, `MerkleNode`, `MerkleLeaf` | Computes BN254 Poseidon Merkle Sum Trees (`depth >= 4`, >=16 leaves) with random 248-bit salts; serves & verifies customer inclusion proofs; verifies computed tree against DB & external anchor. | Pads trees >16 customers to 32/64 leaves, which exceeds hardcoded `SOLVENCY_MST_D4_V1` circuit max (`16`); concurrent build race throws `500` `DataIntegrityViolationException` instead of `409`. |
| **`proof`** | `ZkProofController`, `ZkProofJobController`, `ZkProofServiceImpl`, `ZkProofJobCoordinator`, `ZkJobExecutorConfig`, `NodeZkEngineClient`, `CircuitRegistryInitializer` | Loads built circuit metadata at startup; executes Circom/snarkjs proving & verification (sync `201` + async `202` on `zkProofJobExecutor` + job polling); verifies stored or submitted proofs against live state. | **Critical**: `@Transactional(readOnly=true)` calls `verifySnapshotMerkleAnchor()` mutator (`ZkProofServiceImpl.java:112->660`); **Node pipe deadlock hazard** reading `stdout`/`stderr` before `waitFor` (`NodeZkEngineClient.java:119-126`); DB connection held for up to 90s during sync Node CLI runs; `evaluateAndPersistVerification` never checks `BankTrustedKey.isRevoked()`; `isSnapshotSuperseded` loads all currency snapshots into RAM; `ProofVerification` & `ProofRecord` lack `@Immutable`/`@PreUpdate`; `ProofStatus.FAILED` unused. |
| **`redis`** | `RedisConfig`, `DashboardCacheInvalidator`, `RedisRateLimiterService`, `RateLimitProperties`, `ApiRateLimitFilter`, `RedisProofJobService` | Lettuce connection setup, `NoOpCacheManager` fallback, `TransactionSynchronization.afterCommit` eviction, atomic Lua rate limiting, TTL proof job state (`proof:job:{id}`) with `ConcurrentHashMap` fallback. | **Critical Security**: `BasicPolymorphicTypeValidator.allowIfBaseType(Object.class)` + `DefaultTyping.EVERYTHING` (`RedisConfig.java:150-153`); `fallbackStore` unbounded memory leak (`RedisProofJobService.java:29`); `updateJob` read-modify-write race; `ApiRateLimitFilter` uses leftmost XFF header & omits transaction endpoints; `.computePrefixWith(c -> "")` discards cache namespacing. |

---

## 6. Complete Frontend Analysis (`frontend/`)

### 6.1 Structure & State Architecture
- **Stack:** React `19.1.0`, React Router `7.6.0`, TypeScript `5.8.3` (`strict`, `noUnusedLocals`, `noUnusedParameters`), Axios `1.9.0`, Vite `6.3.5` (CLI `6.4.6` in runtime).
- **Routing (`src/routes/AppRouter.tsx` & `ProtectedRoute.tsx`):**
  - Public routes: `/` (`HomePage`), `/login` (`LoginPage`), `/register` (`RegisterPage`), `*` (`NotFoundPage`).
  - Role-guarded routes (`ProtectedRoute` redirects unauthenticated users to `/login` and unauthorized roles to their home portal `/admin`, `/auditor`, or `/dashboard`):
    - `CUSTOMER | ADMIN`: `/dashboard`, `/accounts/:accountId`, `/deposit`, `/withdraw`, `/transfer`, `/transactions`
    - `ADMIN`: `/admin`
    - `AUDITOR`: `/auditor`
    - `ADMIN | AUDITOR`: `/snapshots/:snapshotId`
    - `CUSTOMER | ADMIN | AUDITOR`: `/verify`
- **Auth State (`src/context/AuthContext.tsx`):** Persists JWT under `localStorage['veriledger_access_token']`. Restores session on mount via `GET /api/v1/auth/me` and registers `logout` with `setUnauthorizedHandler(logout)` in `services/api.ts` so any API `401` clears local state. *Quirk:* `login()`/`register()` set both `token` and `user`, triggering a redundant immediate `/auth/me` call inside `useEffect([token])`.
- **API Barrel & Client (`src/api/client.ts`, `src/services/*.ts`):** `client.ts` re-exports `api.ts`, `accountService.ts`, `transactionService.ts`, and `proofService.ts`. `api.ts` configures Axios (`timeout: 30000` ms, Bearer token interceptor, `401` interceptor, `extractApiErrorMessage` parsing `ApiError.validationErrors`).

### 6.2 Reusable Components (`src/components/`)
- `Layout`, `Navbar`, `Sidebar`: Responsive shell adapting navigation items by role (`Overview`, `Customer`, `Admin`, `Auditor`, `Verify Proof`).
- `ProtectedRoute`: Session spinner + RBAC redirect.
- `BalanceCard`: KPI summary card with `StatusBadge` slot.
- `StatusBadge`: Color-coded status pills (*Gap:* Milestone 13 `QUEUED`/`PROCESSING` job statuses default to `pill-neutral`).
- `TransactionTable`: Displays transactions (`Bank Cash` for null source/destination accounts, formatted minor units, truncated idempotency key). *Bug:* status column hardcodes `<span className="badge-up">{tx.status}</span>` rather than using `StatusBadge`.

### 6.3 Pages, Validation, & Incomplete Integrations (`src/pages/`)
- **Financial & Account Pages (`CustomerDashboardPage`, `AccountDetailsPage`, `DepositPage`, `WithdrawalPage`, `TransferPage`, `TransactionHistoryPage`):** Strictly avoid floating-point money calculations by converting major units via `parseMajorToMinorUnits()` (`/^\d+(\.\d{1,2})?$/`) and formatting with `formatMinorUnits()` (`src/utils/currency.ts`). Transfer/Deposit/Withdraw preserve `Idempotency-Key` across failed retries and reset on success. `CustomerDashboardPage` includes self-service Merkle inclusion proof verification (`fetchCustomerInclusionProof` + `verifyMerkleInclusionProof`). *Gaps:* account creation/displays hardcode `INR`; transfer/withdrawal selectors do not filter out `FROZEN`/`CLOSED` accounts; `CustomerDashboardPage` double-fetches on initial mount due to `useCallback` dependencies.
- **Operations & Auditor Pages (`AdminDashboardPage`, `AuditorDashboardPage`, `SnapshotDetailsPage`, `ProofVerificationPage`):**
  - `AdminDashboardPage` orchestrates reconciliation, audit chain checks, snapshots, and WORM checkpoints (uses neutral `.status-info` styling even when actions fail).
  - `AuditorDashboardPage` shows auditor assignments and snapshot audit status with a privacy-isolation banner (exhibits N+1 API requests per snapshot to load attestations/trees/proofs).
  - `SnapshotDetailsPage` handles auditor assignment, review submission, proof eligibility promotion, evidence attachment (*only exposes 3 of 6 `EvidenceType` values*), Merkle tree building/anchoring/comparison, attestation listing/revocation, and ZK proof generation.
  - `ProofVerificationPage` supports `?proofId=`, stored proof verification, custom JSON submission, tampered-proof/vkey simulation buttons, and displays all 5 `VerificationOutcome` labels.
- **Health (`HomePage`):** Renders `/api/v1/health` (`service`, `status`, `milestone`), omitting the new Milestone 13 `redis` field even though `HealthStatus` (`types/api.ts`) declares `redis?: string`.
- **Unused / Unwired Service Functions (`proofService.ts`):** Five exported functions have no callers in any page/component: `generateZkProofAsync`, `fetchProofJobStatus` (Milestone 13 async ZK job APIs), `fetchSnapshotReconciliationForAuditor`, `fetchTrustedBankKeys`, and `fetchProofVerifications`. Additionally, `SnapshotDetailsPage` calls synchronous `generateZkProof` with Axios `30s` timeout while the backend allows `45s` (`NodeZkEngineClient`).

---

## 7. Database Analysis & ER Diagram

### 7.1 Migration & Trigger Architecture
- **Schema Migrations (`db/migration/V1..V13`):** 25 tables and 1 sequence (`ledger_entry_seq`).
- **Immutability Triggers:** Maintained in two parallel locations:
  - Production: `db/triggers/postgresql/` (`V4`, `V7`, `V9`, `V12`, `V14`) using PL/pgSQL (`reject_immutable_record_mutation`, `reject_finalized_snapshot_mutation`, `guard_snapshot_review_transition`, `REVOKE UPDATE, DELETE ... FROM PUBLIC`).
  - Test (`test` profile): `src/test/resources/db/triggers/h2/` backed by Java `org.h2.api.Trigger` implementations (`H2ImmutableRecordTrigger`, `H2ImmutableTransactionTrigger`, `H2ImmutableSnapshotTrigger`).

### 7.2 Complete Schema Inventory (`V1`–`V14`)

| Table (Migration) | PK & Key Columns / Constraints | Foreign Keys & Cardinalities | Key Indexes |
| --- | --- | --- | --- |
| **`users`** (`V1`) | `id UUID PK`, `email` (`UNIQUE`), `role` (`CUSTOMER\|ADMIN\|AUDITOR`), `password_hash`, `created_at` | — | `idx_users_role` |
| **`accounts`** (`V1`) | `id UUID PK`, `user_id`, `account_number` (`UNIQUE`), `currency` (`LEN=3`), `status` (`ACTIVE\|FROZEN\|CLOSED`) | `user_id -> users.id` (`N:1`) | `idx_accounts_user_id` |
| **`ledger_accounts`** (`V1`,`V2`) | `id UUID PK`, `account_name`, `account_type` (`BANK_CASH_ASSET\|CUSTOMER_DEPOSIT_LIABILITY`), `status` (`ACTIVE\|INACTIVE`), `UNIQUE(account_name, currency)` | `owner_account_id -> accounts.id` (`1:1` nullable `UNIQUE`) | `idx_ledger_accounts_type_currency` |
| **`financial_transactions`** (`V1`,`V3`) | `id UUID PK`, `idempotency_key` (`UNIQUE`), `transaction_type` (`DEPOSIT\|WITHDRAWAL\|TRANSFER\|REVERSAL`), `amount_minor > 0`, `status` (`PENDING\|COMPLETED\|FAILED`), `posted_at` | `initiated_by -> users.id` (`N:1`), `reversed_transaction_id -> self` (`1:1 UNIQUE`), `corrected_from_transaction_id -> self` (`N:1`) | `idx_transactions_initiated_by`, `created_at`, `reversed_tx_id`, `corrected_from_tx_id` |
| **`ledger_entries`** (`V1`,`V3`,`V6`) | `id UUID PK`, `entry_side` (`DEBIT\|CREDIT`), `amount_minor > 0`, `ledger_sequence BIGINT UNIQUE` (`DEFAULT NEXTVAL('ledger_entry_seq')`), `posted_at` | `transaction_id -> financial_transactions.id` (`N:1`), `ledger_account_id -> ledger_accounts.id` (`N:1`) | `transaction_id`, `ledger_account_id`, `(ledger_account_id, created_at)`, `currency`, `posted_at`, `ledger_sequence` |
| **`audit_chain_head`** (`V3`) | `id INT PK` (`CHECK id = 1`), `latest_sequence BIGINT`, `latest_hash CHAR(64)` | — | PK |
| **`audit_events`** (`V3`) | `id UUID PK`, `sequence_number > 0 UNIQUE`, `action`, `entity_type`, `entity_id`, `event_payload TEXT`, `previous_hash CHAR(64)`, `event_hash CHAR(64) UNIQUE` | `actor_id -> users.id` (`N:1` nullable) | `actor_id`, `(entity_type, entity_id)`, `occurred_at`, `correlation_id` |
| **`outbox_events`** (`V5`) | `id UUID PK`, `aggregate_type/id`, `topic`, `payload TEXT`, `status` (`PENDING\|PUBLISHED\|FAILED`), `retry_count >= 0`, `next_attempt_at` | — | `(status, next_attempt_at, created_at)`, `(aggregate_type, aggregate_id)` |
| **`processed_events`** (`V5`) | `id UUID PK`, `UNIQUE(consumer_name, event_id)`, `topic`, `processed_at` | — | `idx_processed_events_topic` |
| **`consumer_failure_logs`** (`V5`) | `id UUID PK`, `consumer_name`, `topic`, `event_id`, `payload TEXT`, `error_message VARCHAR(1000)`, `failed_at` | — | `idx_consumer_failure_logs_failed_at` |
| **`financial_snapshots`** (`V6`,`V8`) | `id UUID PK`, `currency`, `cutoff_time`, `ledger_watermark >= 0`, `account_count >= 0`, `total_liabilities_minor >= 0`, `total_bank_assets_minor`, `status` (`CREATED\|COMPLETED\|FAILED`), `reconciliation_passed`, `review_status` (`CREATED\|RECONCILED\|UNDER_EXTERNAL_REVIEW\|APPROVED\|REJECTED\|ELIGIBLE_FOR_PROOF`), `approved_review_id` *(no FK)* | `supersedes_snapshot_id -> self` (`N:1`), `created_by -> users.id` (`N:1`) | `(currency, created_at DESC)`, `status` |
| **`snapshot_balances`** (`V6`) | `id UUID PK`, `UNIQUE(snapshot_id, account_id)`, `balance_minor >= 0`, `total_credits_minor`, `total_debits_minor` | `snapshot_id -> financial_snapshots.id`, `account_id -> accounts.id`, `ledger_account_id -> ledger_accounts.id` | `snapshot_id`, `account_id` |
| **`auditor_assignments`** (`V8`) | `id UUID PK`, `UNIQUE(auditor_id, snapshot_id)`, `status` (`ASSIGNED\|IN_REVIEW\|COMPLETED`) | `auditor_id -> users.id`, `snapshot_id -> financial_snapshots.id`, `assigned_by -> users.id` | `(auditor_id, assigned_at DESC)`, `snapshot_id` |
| **`audit_reviews`** (`V8`) | `id UUID PK`, `decision` (`APPROVED\|REJECTED`), `findings TEXT`, `assignment_id` (`UNIQUE`) | `assignment_id -> auditor_assignments.id` (`1:1`), `snapshot_id -> financial_snapshots.id`, `auditor_id -> users.id` | `idx_audit_reviews_snapshot` |
| **`audit_evidence`** (`V8`) | `id UUID PK`, `evidence_type` (6 types CHECK), `content_digest CHAR(64)`, `summary TEXT` | `snapshot_id -> financial_snapshots.id`, `review_id -> audit_reviews.id` (nullable), `submitted_by -> users.id` | `(snapshot_id, created_at ASC)` |
| **`audit_checkpoints`** (`V8`) | `id UUID PK`, `checkpoint_code UNIQUE`, `latest_sequence >= 0`, `audit_chain_hash CHAR(64)`, `status` (`ANCHORED\|VERIFIED\|MISMATCH`) | — | `(anchored_at DESC)` |
| **`external_anchors`** (`V8`) | `id UUID PK`, `UNIQUE(snapshot_id, anchor_type)`, `merkle_root CHAR(64)`, `status` (`ANCHORED\|VERIFIED\|MISMATCH`) | `snapshot_id -> financial_snapshots.id`, `approval_reference -> audit_reviews.id` | `idx_external_anchors_snapshot` |
| **`bank_trusted_keys`** (`V10`) | `id UUID PK`, `key_id UNIQUE`, `public_key_base64`, `valid_until > valid_from`, `revoked BOOLEAN` | `created_by -> users.id` | `idx_bank_trusted_keys_institution` |
| **`bank_attestations`** (`V10`) | `id UUID PK`, `snapshot_id`, `asset_amount_minor >= 0`, `attestation_digest CHAR(64)`, `signature`, `status` (`ACCEPTED\|REJECTED\|SUPERSEDED\|REVOKED`) | `snapshot_id -> financial_snapshots.id`, `submitted_by -> users.id` | `(snapshot_id, verified_at DESC)`, `status` |
| **`merkle_trees`** (`V11`) | `id UUID PK`, `snapshot_id UNIQUE`, `root_hash CHAR(64)`, `root_sum_minor >= 0`, `leaf_count >= 2`, `tree_depth >= 1`, `anchor_match` | `snapshot_id -> financial_snapshots.id` (`1:1`), `created_by -> users.id` | `uk_merkle_trees_snapshot` |
| **`merkle_nodes`** (`V11`) | `id UUID PK`, `UNIQUE(tree_id, node_level, node_index)`, `node_hash CHAR(64)`, `node_sum_minor >= 0`, `left_child_id`, `right_child_id` *(no FK)* | `tree_id -> merkle_trees.id` | `(tree_id, node_level)` |
| **`merkle_leaves`** (`V11`) | `id UUID PK`, `UNIQUE(tree_id, leaf_index)`, `balance_minor >= 0`, `salt_hex CHAR(64)`, `leaf_hash CHAR(64)`, `empty_leaf` | `tree_id -> merkle_trees.id`, `node_id -> merkle_nodes.id`, `account_id -> accounts.id` (nullable) | `(tree_id, account_id)` |
| **`circuit_versions`** (`V13`) | `id UUID PK`, `circuit_version UNIQUE`, `vkey_version UNIQUE`, `tree_depth >= 1`, `max_leaves >= 2`, `vkey_sha256 CHAR(64)`, `active` | — | Uniques on circuit & vkey |
| **`proof_records`** (`V13`) | `id UUID PK`, `total_liabilities_minor >= 0`, `attested_assets_minor >= 0`, `solvent`, `status` (5 CHECK values), `proof_hash CHAR(64)` | `snapshot_id -> financial_snapshots.id`, `merkle_tree_id -> merkle_trees.id`, `attestation_id -> bank_attestations.id`, `generated_by -> users.id` | `(snapshot_id, generated_at DESC)` |
| **`proof_verifications`** (`V13`) | `id UUID PK`, `snapshot_id` *(no FK)*, `outcome` (5 CHECK values), `cryptographically_valid`, `solvent`, `details` | `proof_id -> proof_records.id` (nullable), `verified_by -> users.id` | `(proof_id, verified_at DESC)` |

### 7.3 Transaction Management
- Multi-account transfers/withdrawals/reversals acquire row-level `PESSIMISTIC_WRITE` (`FOR UPDATE`) locks on `LedgerAccount` rows in **ascending UUID order** to prevent deadlocks.
- `TransactionServiceImpl` uses `TransactionTemplate` for explicit idempotency retry/conflict boundaries, plus `Propagation.REQUIRES_NEW` for logging failed withdrawals/transfers/bank attestations cleanly even when the outer transaction rolls back.
- **Note on missing FKs:** `financial_snapshots.approved_review_id`, `merkle_nodes.{left_child_id,right_child_id}`, and `proof_verifications.snapshot_id` omit database foreign key constraints.

### 7.4 Mermaid Entity-Relationship Diagram

```mermaid
erDiagram
    users ||--o{ accounts : "owns"
    users ||--o{ financial_transactions : "initiates"
    users ||--o{ audit_events : "triggers"
    users ||--o{ financial_snapshots : "creates"
    users ||--o{ auditor_assignments : "assigned_to / assigns"
    users ||--o{ audit_reviews : "authors"
    users ||--o{ bank_trusted_keys : "registers"
    users ||--o{ bank_attestations : "submits"
    users ||--o{ proof_records : "generates"
    users ||--o{ proof_verifications : "verifies"

    accounts ||--o| ledger_accounts : "maps_1_to_1"
    accounts ||--o{ snapshot_balances : "snapshotted_in"
    accounts ||--o{ merkle_leaves : "included_as"

    financial_transactions ||--|{ ledger_entries : "posts_balanced"
    financial_transactions ||--o| financial_transactions : "reverses"
    financial_transactions ||--o{ financial_transactions : "corrects"
    ledger_accounts ||--o{ ledger_entries : "accumulates"

    financial_snapshots ||--o{ snapshot_balances : "contains"
    financial_snapshots ||--o{ financial_snapshots : "supersedes"
    financial_snapshots ||--o{ auditor_assignments : "assigned_via"
    financial_snapshots ||--o{ audit_reviews : "reviewed_by"
    financial_snapshots ||--o{ audit_evidence : "evidenced_by"
    financial_snapshots ||--o{ external_anchors : "anchored_by"
    financial_snapshots ||--o{ bank_attestations : "attested_by"
    financial_snapshots ||--o| merkle_trees : "hashed_into"
    financial_snapshots ||--o{ proof_records : "proven_by"

    auditor_assignments ||--o| audit_reviews : "produces"
    audit_reviews ||--o{ audit_evidence : "references"
    audit_reviews ||--o{ external_anchors : "approves"

    merkle_trees ||--|{ merkle_nodes : "contains"
    merkle_trees ||--|{ merkle_leaves : "contains"
    merkle_nodes ||--o| merkle_leaves : "backs"

    bank_attestations ||--o{ proof_records : "verifies_assets_for"
    proof_records ||--o{ proof_verifications : "audited_by"
```

---

## 8. Complete API Documentation

All backend endpoints return a uniform `ApiResponse<T>` envelope (`{ success, message, data, timestamp }`), except failures returned as `ApiError` (`{ status, error, message, path, timestamp, validationErrors }`) and Actuator endpoints.

### 8.1 Implemented Spring Boot Endpoints (`/api/v1/*` & `/actuator/*`)

| Domain | Method & URL | Auth / Rate Limit | Request Params / Body | Response DTO & Statuses | Backend Flow & DB Operations |
| --- | --- | --- | --- | --- | --- |
| **Health** | `GET /api/v1/health` | `permitAll` | None | `200` `Map<String, String>` (`service, status, milestone="13", redis`) | Pings optional `RedisConnectionFactory`. |
| **Actuator** | `GET /actuator/health`, `GET /actuator/prometheus`, `GET /actuator/metrics`, `GET /actuator/info` | `permitAll` (health, prometheus); others auth | Optional metric path | `200` JSON / Prometheus text | Exposes DB/Redis health + Micrometer metrics (`veriledger.*`). |
| **Identity** | `POST /api/v1/auth/register` | `permitAll`; Rate: `5/3600s`/IP | `RegisterRequest(name, email, password[8..72])` | `201` `AuthResponse` / `400`, `409`, `429` | Checks email uniqueness, BCrypt hash, inserts `users` (`Role.CUSTOMER`), issues JWT. |
| | `POST /api/v1/auth/login` | `permitAll`; Rate: `5/60s`/IP | `LoginRequest(email, password)` | `200` `AuthResponse` / `401`, `429` | Queries `users` by email, verifies BCrypt, signs JWT. |
| | `GET /api/v1/auth/me` | Authenticated | JWT principal | `200` `UserResponse` / `401` | Reads `users` by principal ID. |
| **Accounts** | `POST /api/v1/accounts` | `CUSTOMER \| ADMIN` | Optional `CreateAccountRequest(currency="INR")` | `201` `AccountResponse` / `400` | Inserts `accounts` + paired `ledger_accounts` + `audit_events`; evicts cache after commit. |
| | `GET /api/v1/accounts/me` | `CUSTOMER \| ADMIN` | Principal | `200` `List<AccountResponse>` | Reads Redis `dashboard:customer:{id}` or queries `accounts` + `ledger_accounts`. |
| | `GET /api/v1/accounts/{accountId}` | `CUSTOMER` (owner) `\| ADMIN` | Path `accountId` | `200` `AccountResponse` / `403`, `404` | Ownership check + `accounts` & `ledger_accounts` select. |
| | `GET /api/v1/admin/accounts` | `ADMIN` | None | `200` `List<AccountResponse>` | Reads Redis `dashboard:admin:accounts` or queries all accounts. |
| **Transactions** | `POST /api/v1/transactions/deposit` | `CUSTOMER \| ADMIN` | `Idempotency-Key`, `DepositRequest(accountId, amountMinor>0, currency)` | `201` (`200` replay) `TransactionResponse` / `409`, `422` | Locks system & customer `ledger_accounts` ASC; inserts tx, 2 `ledger_entries`, `audit_events`, 2 `outbox_events`. |
| | `POST /api/v1/transactions/withdraw` | `CUSTOMER \| ADMIN` | `Idempotency-Key`, `WithdrawalRequest` | `201` (`200` replay) / `409`, `422` | Locks ledgers, verifies derived balance >= amount (`REQUIRES_NEW` audit on insufficient funds), inserts tx + 2 entries + outbox. |
| | `POST /api/v1/transactions/transfer` | `CUSTOMER \| ADMIN` | `Idempotency-Key`, `TransferRequest(sourceAccountId, destId/Number, amountMinor, currency)` | `201` (`200` replay) / `400`, `403`, `409`, `422` | Locks source & dest ledgers ASC, verifies source balance, posts debit/credit across accounts + audit + outbox. |
| | `GET /api/v1/transactions/me` | `CUSTOMER \| ADMIN` | Principal | `200` `List<TransactionResponse>` | Reads user transactions + batch `ledger_entries`. |
| | `GET /api/v1/transactions/account/{accountId}` | `CUSTOMER` (owner) `\| ADMIN` | Path `accountId` | `200` `List<TransactionResponse>` / `403`, `404` | Ownership check + `ledger_entries` by ledger account. |
| | `GET /api/v1/admin/transactions` | `ADMIN` | None | `200` `List<TransactionResponse>` | All `financial_transactions` + batch `ledger_entries`. |
| **Ledger** | `GET /api/v1/ledger/accounts/{accountId}/balance` | `CUSTOMER` (owner) `\| ADMIN \| AUDITOR` | Path `accountId` | `200` `AccountBalanceResponse` | Sums `CREDIT - DEBIT` in `ledger_entries`. |
| | `GET /api/v1/ledger/transactions/{transactionId}/entries` | `CUSTOMER` (involved) `\| ADMIN \| AUDITOR` | Path `transactionId` | `200` `List<LedgerEntryResponse>` | Queries `ledger_entries` for tx. |
| | `GET /api/v1/admin/ledger/reconcile` | `ADMIN` | `?currency=INR` | `200` `ReconciliationReportResponse` | Reads `dashboard:admin:summary` (bug: ignores `?currency`) or reconciles `ledger_entries` debits/credits/assets/liabilities. |
| | `GET /api/v1/admin/ledger/liabilities` | `ADMIN` | `?currency=INR` | `200` `List<AccountBalanceResponse>` | Per-account sums on `CUSTOMER_DEPOSIT_LIABILITY`. |
| | `GET /api/v1/admin/ledger/totals` | `ADMIN` | `?currency=INR` | `200` `DebitCreditTotalsResponse` | Global sums on `ledger_entries`. |
| | `POST /api/v1/admin/ledger/reversals` | `ADMIN` | Opt `Idempotency-Key`, `ReversalRequest(originalTxId, reason, correctedAmountMinor)` | `201` (`200` replay) `ReversalResponse` / `409`, `422` | Locks ledgers, posts inverted `REVERSAL` + optional correction tx, checks non-negative liability balances, audits & outboxes. |
| **Audit** | `GET /api/v1/audit/events` | `ADMIN \| AUDITOR` | None | `200` `List<AuditEventResponse>` | Selects all `audit_events`. |
| | `GET /api/v1/audit/events/{entityType}/{entityId}` | `ADMIN \| AUDITOR` | Paths `entityType`, `entityId` | `200` `List<AuditEventResponse>` | Queries `audit_events` for entity. |
| | `GET /api/v1/audit/verify` | `ADMIN \| AUDITOR` | None | `200` `AuditChainVerificationResponse` | Walks entire SHA-256 chain against `audit_chain_head`. |
| **Snapshots** | `POST /api/v1/snapshots/generate` | `ADMIN` | Optional `GenerateSnapshotRequest(currency, reason, supersedesSnapshotId)` | `201` (or `422` if incomplete) `SnapshotResponse` | Captures `MAX(ledger_sequence)`, runs completeness checks, inserts `financial_snapshots`, `snapshot_balances`, 3 baseline `audit_evidence`, audit & outbox. |
| | `GET /api/v1/snapshots` | `ADMIN \| AUDITOR` | `?currency` | `200` `List<SnapshotResponse>` | Reads Redis `dashboard:admin:snapshots:{cur}` or DB. |
| | `GET /api/v1/snapshots/{snapshotId}` | `ADMIN \| AUDITOR` | Path `snapshotId` | `200` `SnapshotResponse` | Loads snapshot + `snapshot_balances`. |
| | `GET /api/v1/snapshots/{snapshotId}/completeness` | `ADMIN \| AUDITOR` | Path `snapshotId` | `200` `PopulationCompletenessReport` | Deserializes stored completeness report JSON. |
| **Auditor** | `GET /api/v1/auditor/auditors` | `ADMIN` | None | `200` `List<UserResponse>` | Queries `users` with `role=AUDITOR`. |
| | `POST /api/v1/auditor/assignments` | `ADMIN` | `AssignAuditorRequest(snapshotId, auditorId)` | `201` `AuditorAssignmentResponse` / `409`, `422` | Assigns auditor (`auditor_assignments`), sets snapshot `UNDER_EXTERNAL_REVIEW`, audits, evicts auditor cache. |
| | `GET /api/v1/auditor/assignments/me` | `AUDITOR` | Principal | `200` `List<AuditorAssignmentResponse>` | Reads Redis `dashboard:auditor:{id}` or queries assignments. |
| | `GET /api/v1/auditor/snapshots/{snapshotId}` | `ADMIN \|` assigned `AUDITOR` | Path `snapshotId` | `200` `SnapshotResponse` (empty balances for auditor) | Privacy-isolated view (`balances = []`). |
| | `GET /api/v1/auditor/snapshots/{snapshotId}/reconciliation` | `ADMIN \|` assigned `AUDITOR` | Path `snapshotId` | `200` `ReconciliationReportResponse` | Runs `ledgerService.reconcile`. |
| | `GET /api/v1/auditor/snapshots/{snapshotId}/evidence` | `ADMIN \|` assigned `AUDITOR` | Path `snapshotId` | `200` `List<AuditEvidenceResponse>` | Queries `audit_evidence`. |
| | `POST /api/v1/auditor/snapshots/{snapshotId}/evidence` | `ADMIN \|` assigned `AUDITOR` | `AttachEvidenceRequest` | `201` `AuditEvidenceResponse` | Inserts `audit_evidence` + SHA-256 digest + audit log. |
| | `POST /api/v1/auditor/snapshots/{snapshotId}/review` | Assigned `AUDITOR` | `SubmitAuditReviewRequest(decision, findings)` | `201` `AuditReviewResponse` / `422` | Validates baseline evidence on `APPROVED`, inserts immutable `audit_reviews`, updates `financial_snapshots.review_status`. |
| | `POST /api/v1/auditor/snapshots/{snapshotId}/eligible-for-proof` | `ADMIN \| AUDITOR` | Path `snapshotId` | `200` `SnapshotResponse` / `422` | Transitions `APPROVED -> ELIGIBLE_FOR_PROOF` (note: missing assignment check for auditors & skips specific auditor eviction). |
| **Anchoring** | `POST /api/v1/anchors/audit-checkpoints` | `ADMIN \| AUDITOR` | None | `201` `AuditCheckpointResponse` | Verifies audit chain, writes WORM file, inserts `audit_checkpoints`. |
| | `GET /api/v1/anchors/audit-checkpoints` | `ADMIN \| AUDITOR` | None | `200` `List<AuditCheckpointResponse>` | Lists checkpoints. |
| | `GET /api/v1/anchors/audit-checkpoints/{checkpointId}/verify` | `ADMIN \| AUDITOR` | Path `checkpointId` | `200` `AnchorVerificationResponse` | Verifies DB chain vs external WORM receipt, updates status. |
| | `POST /api/v1/anchors/merkle-roots` | `ADMIN \| AUDITOR` | `AnchorMerkleRootRequest(snapshotId, merkleRoot)` | `201` `ExternalAnchorResponse` | Checks `APPROVED`/`ELIGIBLE_FOR_PROOF`, writes WORM receipt, inserts `external_anchors`. |
| | `GET /api/v1/anchors/merkle-roots` | `ADMIN \| AUDITOR` | None | `200` `List<ExternalAnchorResponse>` | Lists anchors. |
| | `GET /api/v1/anchors/merkle-roots/{snapshotId}/verify` | `ADMIN \| AUDITOR` | Optional `?candidateMerkleRoot` | `200` `AnchorVerificationResponse` | Verifies WORM file digest, liabilities, watermark, and root hash. |
| **Attestation** | `POST /api/v1/attestations/keys` | `ADMIN` | `RegisterBankKeyRequest` | `201` `BankTrustedKeyResponse` | Decodes Ed25519 SPKI key, inserts `bank_trusted_keys`. |
| | `POST /api/v1/attestations/keys/{keyId}/revoke` | `ADMIN` | `?reason` | `200` `BankTrustedKeyResponse` | Sets `revoked=true` on `bank_trusted_keys`. |
| | `GET /api/v1/attestations/keys` | `ADMIN \| AUDITOR` | None | `200` `List<BankTrustedKeyResponse>` | Lists all trusted keys. |
| | `POST /api/v1/attestations` | `ADMIN \| AUDITOR` | `SubmitBankAttestationRequest` | `201` `BankAttestationResponse` / `422` | Validates snapshot, scope, timestamps, Ed25519 sig; logs `REJECTED` on failure or supersedes old & inserts `ACCEPTED`. |
| | `POST /api/v1/attestations/{attestationId}/revoke` | `ADMIN \| AUDITOR` | `?reason` | `200` `BankAttestationResponse` | Sets status `REVOKED`. |
| | `GET /api/v1/attestations/snapshot/{snapshotId}` | `ADMIN \| AUDITOR` | Path `snapshotId` | `200` `List<BankAttestationResponse>` | Lists snapshot attestations. |
| | `GET /api/v1/attestations/snapshot/{snapshotId}/active` | `ADMIN \| AUDITOR` | Path `snapshotId` | `200` `BankAttestationResponse` / `422` | Returns non-expired `ACCEPTED` attestation. |
| **Merkle** | `POST /api/v1/merkle/snapshots/{snapshotId}/build` | `ADMIN \| AUDITOR` | Path `snapshotId` | `201` `MerkleTreeResponse` / `409`, `422` | Pads >=16 leaves, computes `PoseidonBn254`, inserts `merkle_trees`, `merkle_nodes`, `merkle_leaves`. |
| | `GET /api/v1/merkle/snapshots/{snapshotId}` | Authenticated | Path `snapshotId` | `200` `MerkleTreeResponse` | Reads `merkle_trees`. |
| | `GET /api/v1/merkle/snapshots/{snapshotId}/accounts/{accountId}/proof` | `CUSTOMER` (owner) `\| ADMIN \| AUDITOR` | Paths `snapshotId`, `accountId` | `200` `MerkleInclusionProofResponse` / `403`, `404` | Ownership check + returns leaf salt & sibling path from `merkle_nodes`. |
| | `POST /api/v1/merkle/verify-proof` | Authenticated | `MerkleInclusionProofResponse` | `200` `ProofVerificationResult` | Stateless `PoseidonBn254` hash & sum recomputation. |
| | `POST /api/v1/merkle/snapshots/{snapshotId}/compare-anchor` | `ADMIN \| AUDITOR` | Path `snapshotId` | `200` (or `409` mismatch) `AnchorComparisonResponse` | Recomputes tree from leaves & verifies against WORM anchor, updates `merkle_trees.anchor_match`. |
| **ZK Proofs & Jobs** | `POST /api/v1/proofs/snapshots/{snapshotId}/generate` | `ADMIN \| AUDITOR`; Rate: `3/600s`/user | Path `snapshotId` | `201` `ProofRecordResponse` / `409`, `422`, `429` | Validates state, executes Groth16 prove & verify CLI, inserts `proof_records` & `proof_verifications`, outboxes `proof-events`. |
| | `POST /api/v1/proofs/snapshots/{snapshotId}/generate-async` | `ADMIN \| AUDITOR`; Rate: `3/600s`/user | Path `snapshotId` | `202` `ProofJobStatusResponse` / `404`, `422`, `429` | Validates eligibility, stores `QUEUED` job in Redis (`proof:job:{id}`), runs prover on `zkProofJobExecutor`. |
| | `GET /api/v1/proofs/jobs/{jobId}/status` | Authenticated (owner `\| ADMIN \| AUDITOR`) | Path `jobId` | `200` `ProofJobStatusResponse` / `403`, `404` | Reads Redis `proof:job:{id}` (or fallback map) with owner/role check. |
| | `GET /api/v1/proofs/{proofId}` | Authenticated | Path `proofId` | `200` `ProofRecordResponse` | Reads `proof_records`. |
| | `GET /api/v1/proofs/snapshots/{snapshotId}` | Authenticated | Path `snapshotId` | `200` `List<ProofRecordResponse>` | Lists proofs for snapshot. |
| | `GET /api/v1/proofs/published` | Authenticated | None | `200` `List<ProofRecordResponse>` | Reads Redis `dashboard:customer:published-proofs` or queries DB. |
| | `POST /api/v1/proofs/{proofId}/verify` | Authenticated; Rate: `30/60s`/IP | Path `proofId` | `200` `ProofVerificationResponse` / `429` | Re-verifies Groth16 + signals + live attestation/anchor state; persists immutable `proof_verifications`. |
| | `POST /api/v1/proofs/verify-independent` | Authenticated; Rate: `30/60s`/IP | `VerifySubmittedProofRequest` | `200` `ProofVerificationResponse` / `429` | Verifies arbitrary submitted Groth16 proof/signals against circuit vkey & snapshot/attestation state. |
| | `GET /api/v1/proofs/circuits` | Authenticated | None | `200` `List<CircuitVersionResponse>` | Reads `circuit_versions`. |
| | `GET /api/v1/proofs/{proofId}/verifications` | `ADMIN \| AUDITOR` | Path `proofId` | `200` `List<ProofVerificationResponse>` | Queries `proof_verifications`. |

### 8.2 Bank Simulator Endpoints (`bank-simulator/src/server.mjs` — `:8090`)
- `GET /health`: `{ service, status: "UP", institution, keyId }` (`200`)
- `GET /api/bank/keys`: returns array containing current in-memory Ed25519 SPKI public key (`200`)
- `POST /api/bank/attestations`: signs attestation JSON for `{ snapshotId, assetAmountMinor, currency, available, accountScope, validitySeconds }` (`201` / `400`)

### 8.3 Missing / Unimplemented Endpoints (Referenced Only by Standard App Needs or Gaps)
- **Account administration**: No endpoints exist to `FREEZE`, `CLOSE`, or unfreeze an `Account` (`AccountStatus.FROZEN` / `CLOSED` cannot be triggered via REST API).
- **Identity lifecycle**: No `POST /api/v1/auth/logout`, `/refresh`, password-reset, OTP, email verification, or admin user-creation endpoints (Admin/Auditor promotion currently relies on direct DB updates or test setup).
- **Pagination**: No list endpoints support `?page`, `?size`, or cursor parameters.
- **Unwired in UI**: `generate-async`, `jobs/{jobId}/status`, `auditor/snapshots/{id}/reconciliation`, `attestations/keys`, and `proofs/{id}/verifications` exist in backend and `proofService.ts` but have **no frontend UI callers**.

---

## 9. Security Audit

### 9.1 Security Controls Working Well
- **Password hashing:** `BCryptPasswordEncoder` (`SecurityConfig.java:50`) with normalized email lookup.
- **JWT validation:** Startup fails fast if `JWT_SECRET` < 32 bytes or invalid expiration (`JwtService.java:24-39`); `JwtAuthenticationFilter` re-fetches authoritative roles from PostgreSQL per request (`lines 53-67`).
- **SQL Injection resilience:** All JPA repositories use parameter binding (`@Param` / derived queries); external anchor paths use `.normalize()` + `.startsWith(storeDirectory.normalize())` (`LocalWormExternalAnchorClient.java:162-168`).
- **Immutability triggers:** Database triggers block `UPDATE`/`DELETE` on financial ledger, audit chain, snapshots, Merkle nodes/leaves, and proof records.
- **Atomic rate limiting:** Redis Lua `INCR` + `EXPIRE` + `TTL` script eliminates classic `GET-then-INCR` race conditions and self-heals missing TTLs (`RedisRateLimiterService.java:18-33`).

### 9.2 Identified Security Vulnerabilities & Gaps

| Severity | Finding & Exact Location | Technical Risk |
| --- | --- | --- |
| **CRITICAL** | **Unrestricted Jackson Polymorphic Typing in Redis** (`RedisConfig.java:150-153`) | `BasicPolymorphicTypeValidator.builder().allowIfBaseType(Object.class)` with `DefaultTyping.EVERYTHING` lets `@class` deserialize arbitrary classpath types from Redis. Any Redis write primitive/compromise escalates to gadget-chain RCE. |
| **CRITICAL** | **Unauthenticated Bank Attestation Minting** (`bank-simulator/src/server.mjs:73-120`) | Port `8090` lacks authentication, TLS, CORS restrictions, and request body size limits (`req.on('data')`). Anyone on the network can forge arbitrary Ed25519 reserve attestations with an unlimited memory DoS vector. |
| **HIGH** | **Revoked Bank Key Bypass on Proof Verification** (`BankAttestationServiceImpl.java:113-132`, `ZkProofServiceImpl.java:415-434`) | Revoking a compromised `BankTrustedKey` does not invalidate existing `ACCEPTED` `BankAttestation`s, and `evaluateAndPersistVerification` never checks `BankTrustedKey.isRevoked()`. Forged attestations issued prior to revocation continue proving `VERIFIED_SOLVENT`. |
| **HIGH** | **Missing Snapshot-Level Auditor Assignment Authorization** (`AuditorWorkflowServiceImpl.java:321`, `AnchoringController`, `BankAttestationController`, `MerkleTreeController`, `ZkProofController`) | `promoteToEligibleForProof` never checks `AuditorAssignmentRepository` (unlike `getAssignedSnapshot`/`submitReview`), and any `AUDITOR` can anchor, attest, build trees, or generate proofs on *any* unassigned snapshot. |
| **HIGH** | **No JWT Revocation, Refresh Tokens, or User Disable State** (`JwtService.java:41-53`, `User.java`, `AuthContext.tsx:24`) | 24-hour stateless tokens (`86400000ms`) cannot be revoked on logout/compromise (even though Redis exists); `User` lacks `enabled`/`locked` status; frontend stores raw JWT in `localStorage` without Nginx `Content-Security-Policy` headers (`frontend/nginx.conf:8-11`). |
| **HIGH** | **Node Subprocess Pipe Deadlock & Error Leakage** (`NodeZkEngineClient.java:119-138`, `ZkProofServiceImpl.java:118-141`) | Reading `stdout.readAllBytes()` before `waitFor(45s)` can deadlock/hang indefinitely on full stderr pipes; raw `stderr` & `IOException` messages return inside `BusinessException` HTTP payloads; running Node.js inside `@Transactional` holds DB pool connections for up to 90s (`POST /verify-independent` is callable by any `CUSTOMER`). |
| **MEDIUM** | **Rate-Limit Bypass & Coverage Gaps** (`ApiRateLimitFilter.java:48, 80-133`, `RedisRateLimiterService.java:56-81`) | Reads leftmost `X-Forwarded-For` hop (spoofable behind multi-hop proxies); lacks account-level lockout on repeated failed logins; rate limiter fails **open** when Redis is down; financial/reversal/account creation endpoints are unthrottled; `POST .../verify` is IP-limited rather than user-limited. |
| **MEDIUM** | **Public Exposure of `/actuator/prometheus` & Cross-User Proof Data** (`SecurityConfig.java:72`, `ZkProofController.java:45-62`) | Unauthenticated `/actuator/prometheus` leaks operational latency and proof metrics; any authenticated `CUSTOMER` can read raw `totalLiabilitiesMinor`, `attestedAssetsMinor`, `proofJson`, and trigger server-side Groth16 CLI subprocesses. |
| **MEDIUM** | **Cross-User Global Idempotency Key Leakage** (`FinancialTransaction.java:35`, `TransactionServiceImpl.java:411-429`) | `idempotency_key` is globally `UNIQUE` across all users instead of `(initiated_by, idempotency_key)`, causing `409 Conflict` across unrelated users. |
| **LOW** | **Weak Password Policy, Minor Timing Channel, & Weak Dev Defaults** (`RegisterRequest.java:18`, `AuthServiceImpl.java:60-72`, `application.yml:79`, `docker-compose.yml`) | Password validation checks length (`8..72` chars; note multi-byte UTF-8 can silently truncate in BCrypt >72 bytes) without complexity/breached rules; missing dummy BCrypt hash when login email is missing; hardcoded developer directory default in `application.yml`; permissive `docker-compose.yml` fallback passwords & HTTP transport. |

---

## 10. Testing Analysis

### 10.1 Verified Automated Test Suites (Run After Final Milestone 13 Edits)

| Component | Command Executed | Scope & Verified Result |
| --- | --- | --- |
| **Backend** | `mvn test` (`backend/`) | **40 / 40 `@Test` methods passed** across **22 test classes** (`0` failures, `0` errors, `0` skipped) using H2 (`MODE=PostgreSQL`), `@EmbeddedKafka` (in Kafka test only), real `NodeZkEngineClient` (for M10/M12/M13-P5), and live local Redis (`localhost:6379` for M13 P2–P5). |
| **Frontend** | `npm.cmd test` & `npm.cmd run build` (`frontend/`) | **4 / 4 tests passed** (`milestone11.test.tsx`); `tsc -b && vite build` compiled `129` modules cleanly. |
| **ZK Engine** | `npm.cmd test` (`zk-engine/`) | **3 / 3 tests passed** (`solvency.test.mjs`). |
| **Bank Simulator** | `npm.cmd test` (`bank-simulator/`) | **1 / 1 test passed** (`simulator.test.mjs`). |

### 10.2 Detailed Test Coverage & Scope Gaps
- **Database Parity Gap (Zero PostgreSQL Integration Tests):** Every backend test runs against **H2 in-memory**, substituting PL/pgSQL triggers (`db/triggers/postgresql/`) with custom Java H2 triggers (`H2Immutable*Trigger.java`). Thus, PL/pgSQL syntax, `REVOKE UPDATE, DELETE` permissions, `READ COMMITTED` snapshot isolation, `SELECT FOR UPDATE` contention/deadlocks, and PostgreSQL sequence gaps (`ledger_entry_seq`) have **zero automated test verification**.
- **Environment Dependencies in M13 Tests:** `Milestone13Phase2*`, `Phase3*`, `Phase4*`, and `Phase5*` hardcode `localhost:6379` + dev Redis credentials (no Testcontainers) and fail in environments without local Redis running.
- **Untested Backend Controllers, Paths & Schedulers:**
  - `AuditChainVerificationScheduler` (`app.audit.verification-enabled=false` in all integration tests).
  - `OutboxPublisher` `@Scheduled` execution, retry/backoff, and `FAILED` transition after `maxRetries` (Kafka test manually calls `publishPendingBatch()` on happy path & DLT only).
  - Never-tested REST endpoints: `GET /api/v1/auth/me`, `GET /api/v1/admin/transactions`, `GET /api/v1/admin/ledger/liabilities`, `GET /api/v1/admin/ledger/totals`, `GET /api/v1/audit/events`, `GET /api/v1/audit/events/{type}/{id}`, `GET /api/v1/auditor/snapshots/{id}/reconciliation`, `GET /api/v1/anchors/audit-checkpoints`, `GET /api/v1/anchors/audit-checkpoints/{id}/verify`, `GET /api/v1/anchors/merkle-roots`, `GET /api/v1/attestations/keys`, `GET /api/v1/attestations/snapshot/{id}`, `GET /api/v1/proofs/snapshots/{id}`.
  - Uncovered failure/concurrency paths: bidirectional transfer deadlocks, concurrent bank attestations, `NodeZkEngineClient` timeout/bad-stdout, revoked `BankTrustedKey` vs existing attestation, `tree.leafCount > 16`, and Redis mid-request outage in `CacheErrorHandler`.
- **Untested Frontend (14 of 15 Pages & 6 of 8 Components):** Only `currency.ts`, `StatusBadge`, `BalanceCard`, `ProtectedRoute` (mocked auth), and 1 outcome in `ProofVerificationPage` (mocked API) are tested. `AuthContext.tsx`, `services/api.ts` (`401` logout / Bearer interceptors), all service modules, `AppRouter.tsx`, and 14 pages (`LoginPage`, `CustomerDashboardPage`, `AdminDashboardPage`, `AuditorDashboardPage`, `SnapshotDetailsPage`, transaction pages, etc.) have **zero Vitest coverage**.
- **Untested Companion Modules:** `bank-simulator` HTTP routes (`/health`, `/api/bank/keys`, `/api/bank/attestations`) have zero HTTP tests (`simulator.test.mjs` only calls in-memory crypto helpers); `zk-engine` CLI scripts (`compile.mjs`, `prove.mjs`, `verify.mjs`, `*.sh`) and >2-customer / 16-customer boundary tests are absent.
- **Runtime Code Coverage:** JaCoCo / V8 coverage instrumentation is not configured in `pom.xml` or `vitest.config.ts`, so exact line/branch percentages are not measured.

---

## 11. DevOps, Infrastructure & Monitoring Analysis

| Component | Configuration Details | Operational Status & Gaps |
| --- | --- | --- |
| **Backend Container (`backend/Dockerfile`)** | 2-stage build (`maven:3.9.9-temurin-21` -> `temurin:21-jre-jammy` + Node.js 22 + `zk-engine` `build/` + `scripts/`). | Configured; runs as `root` (no `USER`), requires pre-compiled `zk-engine/build/` in build context (no `circom` binary inside image). |
| **Frontend Container (`frontend/Dockerfile`, `nginx.conf`)** | 2-stage build (`node:22-alpine` -> `nginx:1.27-alpine`), SPA `try_files`, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`. | Configured; relies on CORS to `:8080` instead of Nginx `/api/` proxying; missing `CSP`, `HSTS`, gzip/cache-control rules. |
| **Orchestration (`docker-compose.yml`)** | 9 services (`postgres`, `kafka`, `kafka-ui`, `redis`, `bank-simulator`, `backend`, `frontend`, `prometheus`, `grafana`), 3 named volumes. | Healthchecks only on `postgres`, `kafka`, `redis`; `restart` policy only on `redis`; Kafka single `PLAINTEXT://kafka:9092` listener is container-only; weak fallback dev secrets; no explicit Docker network block. |
| **CI/CD & Cloud** | `.github/workflows`, IaC (Terraform/K8s/Helm) | **Not implemented** (zero CI pipelines or cloud manifests exist). |
| **Prometheus & Grafana (`monitoring/`)** | `prometheus.yml` scrapes `backend:8080/actuator/prometheus` (15s); 9-panel `veriledger-overview.json`. | **Metric gaps**: Dashboard Panel 5 queries `http_server_requests_seconds_bucket`, but `application.yml` does not enable HTTP server percentile histograms; average latency panels use `clamp_min(rate(..._count[5m]), 1)`, distoring averages when throughput < 1 req/s; `veriledger.auditor.review.duration` timer & `snapshots.generated`/`zk.proof.generated` counters are missing from dashboard. |
| **Logging & Config (`application.yml`, `.env.example`, `.gitignore`)** | `logging.level.com.veriledger: ${LOG_LEVEL:INFO}`; `.gitignore` excludes `.env`, `target/`, `node_modules/`. | No structured JSON logging, log rotation, or correlation-ID MDC logging; `app.anchoring.store-dir` has developer-specific default Windows path (`C:/Users/johns/.local/data/external-anchors`). |

---

## 12. End-to-End Workflows

### 12.1 Money Movement, Double-Entry Ledger, Audit Chain & Kafka Outbox

```mermaid
sequenceDiagram
    actor Customer
    participant UI as "React WithdrawalPage / api.ts"
    participant Sec as "JwtAuthFilter & SecurityConfig"
    participant Ctrl as "TransactionController"
    participant TxSvc as "TransactionServiceImpl"
    participant LedSvc as "LedgerServiceImpl & AuditServiceImpl"
    participant DB as "PostgreSQL (ACID + Triggers)"
    participant Out as "OutboxPublisher -> Kafka"
    participant Redis as "DashboardCacheInvalidator -> Redis"

    Customer->>UI: Submit withdrawal (amount, accountId)
    UI->>Sec: POST /api/v1/transactions/withdraw (Bearer JWT, Idempotency-Key)
    Sec->>DB: CustomUserDetailsService loads active UserPrincipal
    Sec->>Ctrl: Authorized (CUSTOMER/ADMIN)
    Ctrl->>TxSvc: withdraw(userId, idempotencyKey, req)
    TxSvc->>DB: Check Idempotency-Key replay
    TxSvc->>DB: SELECT ... FOR UPDATE on LedgerAccounts (ordered UUID ASC)
    TxSvc->>DB: Derive Credits - Debits balance
    alt Insufficient Balance
        TxSvc->>DB: REQUIRES_NEW AuditService (WITHDRAWAL_REJECTED) + rollback
        TxSvc-->>UI: 422 UNPROCESSABLE_ENTITY (ApiError)
    else Sufficient Balance
        TxSvc->>DB: INSERT financial_transactions (COMPLETED)
        TxSvc->>LedSvc: postJournal (DEBIT customer, CREDIT bankCash, debits == credits)
        LedSvc->>DB: NEXTVAL('ledger_entry_seq') + INSERT 2 immutable ledger_entries
        TxSvc->>LedSvc: AuditService lock audit_chain_head(id=1) + INSERT chained audit_events
        TxSvc->>DB: OutboxService INSERT 2 outbox_events (PENDING)
        DB-->>TxSvc: Commit ACID Transaction
        TxSvc->>Redis: afterCommit -> Evict dashboard:customer:{userId} & admin caches
        TxSvc-->>UI: 201 CREATED TransactionResponse
        Out->>DB: Poll PENDING outbox_events -> KafkaTemplate.send(transaction-events, ledger-events)
        Out->>Kafka: Publish FinancialEventPayload -> ReconciliationEventConsumer verifies debits==credits
    end
```

### 12.2 Snapshot -> Auditor -> Merkle -> Attestation -> Async ZK Solvency Proof Pipeline

```mermaid
sequenceDiagram
    actor Admin
    actor Auditor
    participant UI as "Admin / Auditor / Snapshot UI"
    participant API as "Snapshot, Auditor, Anchor, Attestation, Merkle, Proof Controllers"
    participant Bank as "Bank Simulator (:8090)"
    participant DB as "PostgreSQL & Local WORM Store"
    participant Redis as "Redis (:6379)"
    participant Exec as "zkProofJobExecutor + zk-engine (Circom/snarkjs)"

    Admin->>API: POST /api/v1/snapshots/generate
    API->>DB: Capture watermark -> Check completeness -> Save FinancialSnapshot (RECONCILED) + 3 evidence rows
    Admin->>API: POST /api/v1/auditor/assignments (snapshotId, auditorId)
    API->>DB: Snapshot -> UNDER_EXTERNAL_REVIEW
    API->>Redis: afterCommit -> Evict dashboard:auditor:{auditorId}
    Auditor->>API: POST /review (APPROVED) & POST /eligible-for-proof
    Auditor->>API: POST /api/v1/merkle/snapshots/{id}/build -> PoseidonBn254 Tree
    Auditor->>API: POST /api/v1/anchors/merkle-roots -> Write WORM merkle-anchor-{id}.json
    Auditor->>Bank: POST /api/bank/attestations -> Obtain Ed25519 Signed Reserve Statement
    Auditor->>API: POST /api/v1/attestations -> Verify key & sig -> Save BankAttestation (ACCEPTED)
    Admin->>API: POST /api/v1/proofs/snapshots/{id}/generate-async (Rate limit: 3/600s/user Lua)
    API->>DB: Validate eligibility
    API->>Redis: SET proof:job:{jobId} = QUEUED (TTL 3600s)
    API-->>UI: 202 ACCEPTED (jobId)
    Exec->>Redis: SET proof:job:{jobId} = PROCESSING (45%)
    Exec->>Exec: Run Node.js scripts/prove.mjs + verify.mjs
    Exec->>DB: INSERT proof_records + proof_verifications + audit_events + outbox_events
    Exec->>Redis: afterCommit evict published-proofs -> SET COMPLETED (100%, proofId)
    UI->>API: GET /api/v1/proofs/jobs/{jobId}/status -> 200 COMPLETED
```

---

## 13. Code Quality and Engineering Audit

- **Architecture & Modularity:** Very clean package-by-feature separation (`controller`/`service`/`repository`/`entity`/`dto`) and clear constructor injection across all Spring services.
- **Concrete Maintainability & Technical Debt Findings:**
  1. **Code Duplication:**
     - SHA-256 hex digest helper duplicated **5 times**: `SnapshotServiceImpl.java:482-488`, `AuditorWorkflowServiceImpl.java:427-435`, `LocalWormExternalAnchorClient.java:170-177`, `Ed25519AttestationCrypto.java:51-58`, `ZkProofServiceImpl.java:594-602`.
     - `TransactionResponse` mapper and idempotency resolution duplicated between `LedgerServiceImpl.java:523-580` and `TransactionServiceImpl.java:449-487, 582-601`.
     - Baseline evidence builder duplicated in `AuditorWorkflowServiceImpl.java:365-415` (`attachBaselineCompletenessEvidence`, dead code) vs `SnapshotServiceImpl.java:450-492`.
  2. **Dead / Placeholder Code:**
     - `LedgerServiceImpl.rejectEntryUpdate` / `rejectEntryDeletion` (`lines 173-187`) have zero runtime callers.
     - `AuditEventConsumer.onAuditEvent` (`AuditEventConsumer.java:29-30`) only logs `INFO` (no-op placeholder).
     - Unused Kafka topics configured in `KafkaTopicConfig.java`: `reconciliation-events`, `snapshot-events`, `attestation-events`, `proof-events`, `ledger-events` lack consumers.
     - Unused enums: `AssignmentStatus.IN_REVIEW`, `ProofStatus.FAILED`.
     - Unused frontend client methods (`proofService.ts`): async ZK job functions (`generateZkProofAsync`, `fetchProofJobStatus`), `fetchSnapshotReconciliationForAuditor`, `fetchTrustedBankKeys`, `fetchProofVerifications`.
  3. **Performance & Scalability Bottlenecks:**
     - **Global Write Serialization (`AuditServiceImpl.java:167-208`):** Every write transaction takes `PESSIMISTIC_WRITE` on `audit_chain_head(id=1)`.
     - **N+1 Queries:** `LedgerServiceImpl.getCustomerLiabilities` (`3N+1`), `SnapshotServiceImpl.generateSnapshot` (`2N` per account), `AuditorWorkflowServiceImpl.getAssignmentsForAuditor` (`N`), and frontend `AuditorDashboardPage`.
     - **Unbounded In-Memory Loads:** `AuditServiceImpl.verifyHashChain()` / `getAllAuditEvents()`, `ZkProofServiceImpl.isSnapshotSuperseded()` (loads all snapshots for currency), and all transaction/account/audit list endpoints lack pagination.
     - **16-Account Proof Ceiling:** `SOLVENCY_MST_D4_V1` fixes `maxLeaves = 16`, blocking proof generation once customer count exceeds 16 accounts.

---

## 14. Missing Features and Prioritized Improvement Recommendations

### Critical Priority
1. **Harden Redis JSON Serialization (`RedisConfig.java:150-153`):** Remove `DefaultTyping.EVERYTHING` + `allowIfBaseType(Object.class)`. Use typed Jackson `RedisSerializer` or restrict `BasicPolymorphicTypeValidator` strictly to `com.veriledger.*` / concrete DTOs.
2. **Fix Read-Only Transaction Crash (`ZkProofServiceImpl.java:112, 660`):** Refactor `AnchoringServiceImpl.verifySnapshotMerkleAnchor` so verification reads do not mutate DB entities inside `@Transactional(readOnly = true)` calls, or make `validateProofGenerationEligibility` read-write / separate pure verification check.
3. **Solve Subprocess Pipe Deadlock & Long TX Hold (`NodeZkEngineClient.java:119-126`, `ZkProofServiceImpl.java:118-141`):** Drain `stdout`/`stderr` concurrently on async reader threads (with max byte caps) *before* `waitFor(timeout)` destroys hung processes, sanitize exception messages, and run Circom/snarkjs proving *outside* `@Transactional` DB connections (writing only validated DB results in short transactions).
4. **Prevent Revoked Key Bypass (`BankAttestationServiceImpl.java:113-132`, `ZkProofServiceImpl.java:415-434`):** On key revocation, mark impacted `ACCEPTED` attestations `REVOKED` (or check `keyRepository.findByKeyId(...)` active/unrevoked state during proof generation and verification).
5. **Remove Circuit 16-Account Limit:** Support larger circuit depths (`depth 10` / `1024+` leaves or recursive/batched aggregation) and align `MerkleSumTreeServiceImpl` leaf sizing cleanly with active `CircuitVersion` capabilities.

### High Priority
6. **Enforce Assigned Auditor Access Across All Snapshot Actions & Protect Customer Proof Access:** Restrict `promoteToEligibleForProof`, anchoring, attestation, Merkle build, and proof generation to admins or the *assigned* auditor; evict specific auditor cache keys after `promoteToEligibleForProof`. Guard `POST /api/v1/proofs/verify-independent` (rate-limit per user ID or restrict heavy proving/verifying) and remove sensitive system liability numbers if customer privacy requires aggregated proof tiers.
7. **JWT Lifecycle, Security Headers & Bank Simulator Auth:** Implement JWT `jti` Redis blocklist on `/logout`, shorter access token TTL (`15m`) + refresh tokens, `User.enabled`/`locked` status, Nginx `Content-Security-Policy` + `HSTS`, and HMAC/mTLS/API-key auth + body size limits on `bank-simulator`.
8. **PostgreSQL & Multi-Instance Concurrency Hardening:** Add Testcontainers-based PostgreSQL integration tests exercising real PL/pgSQL triggers; use `FOR UPDATE SKIP LOCKED` in `OutboxPublisher` (without holding DB locks during network I/O); fix `IdempotentEventProcessor` (`REQUIRES_NEW` or `INSERT ... ON CONFLICT DO NOTHING`); add partial unique index `(snapshot_id) WHERE status='ACCEPTED'` on `bank_attestations`; wrap snapshot watermark calculation to guard against uncommitted sequence gaps (`WAIT_FOR_SEQUENCE` / advisory lock).
9. **Fix Cache Key & WORM Rollback Consistency:** Include `currency` in `LedgerServiceImpl.reconcile` cache key (`'dashboard:admin:summary:' + #currency`), and move `LocalWormExternalAnchorClient.writeOnce` into a clean compensating cleanup or two-phase receipt naming to avoid permanent orphan lockout files on DB rollback.

### Medium Priority
10. **Rate Limiting & Identity Enhancements (`ApiRateLimitFilter.java`, `TransactionServiceImpl`):** Parse rightmost untrusted IP in `X-Forwarded-For`, normalize IPv6, add per-account login lockout, expose `Retry-After`/`X-RateLimit-*` via CORS `exposedHeaders`, restrict `/actuator/prometheus` to internal/admin network, and scope `idempotency_key` uniqueness per `(initiated_by, idempotency_key)`.
11. **Eliminate N+1 Queries & Add Pagination:** Replace ledger/snapshot `2N`/`3N` loops with `GROUP BY ledger_account_id` aggregate queries, load snapshots in bulk for auditor assignments, add Spring `Pageable` across transactions/accounts/audit events, and stream `verifyHashChain()` checks in pages.
12. **Wire UI Async ZK Proofs & Fix UI Defects:** Integrate `generateZkProofAsync` + `fetchProofJobStatus` polling in `SnapshotDetailsPage.tsx`, map `QUEUED`/`PROCESSING` in `StatusBadge`, fix `TransactionTable` status badge bug, add all 6 `EvidenceType` options, expose account freeze/close admin actions, and add comprehensive Vitest + Playwright UI tests.
13. **Fix Monitoring & CI/CD Gaps:** Enable `management.metrics.distribution.percentiles-histogram.http.server.requests: true` for Prometheus buckets, fix Grafana `clamp_min` latency PromQL queries, configure JSON logging, add GitHub Actions CI (`mvn test`, `npm test`, security scans), and remove developer Windows path defaults from `application.yml`.

### Low Priority
14. **Code Cleanup:** Consolidate duplicated SHA-256 helpers and DTO mappers into `common` utilities, delete dead methods (`rejectEntryUpdate/Deletion`, `attachBaselineCompletenessEvidence`), consume or remove unused Kafka topics, fix `LocalWorm` + `AuditEvent` entity `@Immutable` annotations and missing DB foreign keys (`approved_review_id`, `merkle_nodes` child FKs, `proof_verifications.snapshot_id`), and align `PROJECT_CONTEXT.md`.

---

## 15. Final Technical Assessment

| Dimension | Assessment | Rationale |
| --- | --- | --- |
| **Project Completeness** | **High (~90% functional)** | All 13 milestones are coded and wired across backend, frontend, Circom ZK engine, bank simulator, Kafka, PostgreSQL, and Redis; missing account lifecycle endpoints (freeze/close), UI async proof polling, and CI/CD. |
| **Architectural Maturity** | **Strong Modular Monolith** | Clean domain package boundaries, transactional outbox, double-entry separation, WORM anchoring abstraction, and non-authoritative Redis cache/limiter boundaries. |
| **Technical Complexity** | **Advanced** | Correctly unifies double-entry SQL invariants, SHA-256 audit hash chaining, Ed25519 signature verification, bit-exact Java/Circom BN254 Poseidon constants, Groth16 SNARK range-proof arithmetic, and atomic Redis Lua rate limiting. |
| **Security Maturity** | **Moderate (Needs Critical Fixes)** | Strong core crypto & RBAC foundation, undermined by Redis polymorphic `Object.class` typing, revoked bank key verification gap, missing snapshot-level auditor checks, no JWT revocation, `localStorage` tokens without CSP, and unauthenticated `bank-simulator`. |
| **Scalability** | **Low-to-Moderate** | Limited by `audit_chain_head` global row write lock, 16-leaf hardcoded Groth16 circuit ceiling, N+1 reconciliation queries, unpaginated list endpoints, and blocking CLI waits inside DB transactions. |
| **Maintainability** | **Good** | Readable, strongly typed Java 21 / TypeScript code with consistent DTOs/error handling, tempered by localized SHA-256/mapper duplication and small H2-vs-Postgres test divergence. |
| **Production Readiness** | **Not Yet Production-Ready (Prototype / Pre-Production Grade)** | Requires resolving Critical & High security, concurrency, subprocess, scalability, and PostgreSQL CI verification items below before handling real customer funds. |

---

## 16. Production-Readiness Roadmap

1. **Phase A — Immediate Security & Correctness Fixes (Week 1–2):**
   - Lock down Redis Jackson typing (`allowIfSubType("com.veriledger.")`); refactor `validateProofGenerationEligibility` read-only TX bug; fix `NodeZkEngineClient` stream draining and move proving outside `@Transactional`; validate revoked bank keys on proof verification; enforce assigned-auditor ownership across all snapshot endpoints; authenticate `bank-simulator` (or replace with real mTLS custody API).
2. **Phase B — PostgreSQL CI, Multi-Node Safety & Concurrency (Week 3–4):**
   - Stand up GitHub Actions CI running Testcontainers **PostgreSQL 16**, **Kafka**, and **Redis** so PL/pgSQL triggers (`V4..V14`) and `READ COMMITTED` concurrency run on every PR; switch Outbox polling to `SKIP LOCKED` outside network waits; add unique constraint on active snapshot attestations and per-user idempotency keys; fix `LedgerServiceImpl.reconcile` currency cache key and `audit_chain_head` throughput (e.g., sharded/batched Merkle-audit anchoring or async sequence batching).
3. **Phase C — ZK Scalability & Auth Hardening (Week 5–6):**
   - Compile multi-tier / higher-capacity Circom circuits (`1024+` leaves or recursive aggregation) to lift the 16-account ceiling; add JWT refresh + Redis revocation + `HttpOnly` cookies / strict `CSP`; replace local WORM directory with immutable S3 Object Lock (`COMPLIANCE` mode) / public ledger anchoring.
4. **Phase D — Full Observability, UI Completion & QA Sign-Off (Week 7–8):**
   - Enable Prometheus HTTP percentile histograms and fix Grafana PromQL alerts; wire async proof job status UI in `SnapshotDetailsPage`; expand frontend Vitest + Playwright E2E tests and k6 load/concurrency benchmarks against PostgreSQL before production launch.
