# Solvexa Production Readiness Checklist

Operational verification checklist mapping completed engineering hardening against remaining production infrastructure prerequisites before live customer custody launch.

---

## 1. Ledger, Transactions & Consistency
- [x] Double-entry accounting invariant enforced per settled transaction (`SUM(DEBIT) == SUM(CREDIT)`)
- [x] Pessimistic account lock (`findWithUserByIdForUpdate`) prevents concurrent freeze/close race during transfers/withdrawals
- [x] `FinancialSnapshot` generated under `Isolation.REPEATABLE_READ` + `PESSIMISTIC_WRITE` lock on `SYSTEM_BANK_CASH_ASSET_<currency>` row
- [x] Idempotent reversal replay handling (`DataIntegrityViolationException` lookup) + positive amount validation
- [x] PostgreSQL `BEFORE UPDATE OR DELETE` immutability triggers (`V4`, `V7`, `V9`, `V12`, `V14`) loaded via `db/triggers/postgresql`

## 2. Database & Migrations
- [x] PostgreSQL 16.8 + Flyway migrations `V1`–`V16` (plus `db/triggers/postgresql`) validated and clean (`spring.jpa.hibernate.ddl-auto: validate`)
- [x] Composite operational indexes added in `V16` (`ledger_entries`, `merkle_nodes`, `merkle_leaves`, `audit_events`, `bank_attestations`)
- [x] Bounded HikariCP pool (`maximum-pool-size: 25`, `minimum-idle: 5`, `connection-timeout: 5000 ms`) + graceful shutdown (`20s`)
- [ ] Split PostgreSQL roles: non-superuser runtime app user (preventing `DROP TRIGGER` / `session_replication_role` bypass) vs. migration owner (`veriledger_app` superuser currently used in `docker-compose.yml`)
- [ ] Managed PostgreSQL Multi-AZ HA, encrypted backups, and Point-in-Time Recovery (PITR)

## 3. Cryptography, Key Lifecycle & Anchoring
- [x] Ed25519 bank attestation verification with replay, clock-skew, staleness, scope, and availability checks
- [x] Full `BankKeyStatus` lifecycle (`PENDING`, `ACTIVE`, `EXPIRED`, `SUPERSEDED`, `REVOKED`, `COMPROMISED`) + `/rotate` and `/compromise` APIs
- [x] Historical verification policy distinguishes routine rotation (`SUPERSEDED`) from security revocation (`COMPROMISED` / `REVOKED`)
- [x] ZK circuit balance bound `MAX_CIRCUIT_AMOUNT_MINOR = (1L << 62) - 1` aligned with `Num2Bits(62)`
- [x] `ProofRecord.vkeySha256` pinned and verified against `CircuitVersion`
- [ ] Execute verifiable multi-party Powers-of-Tau + Phase-2 MPC ceremony for production `.zkey` / `verification_key.json`
- [ ] Replace ephemeral `bank-simulator` with HSM/KMS-backed bank custody adapter + mTLS
- [ ] Replace `LocalWormExternalAnchorClient` local disk JSON store with S3 Object Lock (Compliance Mode) or decentralized timestamping

## 4. Scalability (Merkle & Zero-Knowledge)
- [x] `MerkleNode` / `MerkleLeaf` `Persistable<UUID>` + Hibernate JDBC batching (`batch_size: 200`) benchmarked up to `10,000` customer accounts (`36.1 s` build, `145 ms` inclusion proof gen, `13 ms` verify)
- [ ] Upgrade ZK circuit from fixed `SolvencyProof(4)` (`16` leaves max) to batch/subtree commitments or recursive ZK (`>16` leaves)
- [ ] Parallelize Poseidon leaf hashing / use batch SQL writers for `100,000+` account snapshots

## 5. Messaging, Caching & Resilience
- [x] Kafka `OutboxPublisher` splits read/claim -> broker `.get(10s)` -> status TX so Hikari connections are never held across broker stalls
- [x] Dedicated `.DLT` topics & idempotent `DeadLetterConsumer` across all 7 domain event topics
- [x] Redis caching + rate limiting + proof-job state with bounded JVM fallback (`MAX_FALLBACK_ENTRIES = 500`) and graceful `RejectedExecutionException` handling
- [ ] Configure TLS/SASL authentication and ACLs on Apache Kafka and Redis Sentinel/Cluster HA

## 6. Security, Observability & CI/CD
- [x] JWT `token_version` (`tv` claim) revokes old tokens on logout, password change, role change, or user disable/lock
- [x] 5-attempt failed login lockout (`15 min` `lockedUntil`) checked safely after lockout window + password verification order preserving anti-enumeration
- [x] `RequestCorrelationFilter` (`X-Request-Id` MDC), strict CSP headers (`SecurityConfig`, `nginx.conf`)
- [x] `veriledger_audit_chain_valid` Prometheus gauge (cached by scheduler), `alerts.yml` (7 rules), Grafana 11-panel dashboard, `.github/workflows/ci.yml`
- [ ] Configure HTTPS/TLS termination at ingress/reverse proxy (`nginx` / Cloud ALB) with automated certificate rotation
- [ ] Integrate secret manager (Vault / Cloud Secrets Manager) and external Alertmanager paging (Slack / PagerDuty)
