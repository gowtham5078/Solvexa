# Solvexa Database Architecture & Schema Reference

Solvexa uses **PostgreSQL 16** as the sole system of record (`Flyway V1–V18`, `spring.jpa.hibernate.ddl-auto=validate`). Redis and Kafka never serve as authoritative financial storage.

## 1. Flyway Migration Inventory
| Version | File / Purpose | Scope |
|---|---|---|
| `V1` | `V1__init_schema.sql` | `users`, `accounts` |
| `V2` | `V2__seed_system_ledger_accounts.sql` | System treasury & bank pooled asset ledger accounts (`BANK_CASH_INR`) |
| `V3` | `V3__milestone4_ledger_hardening_and_audit.sql` | `ledger_accounts`, `financial_transactions`, `ledger_entries`, `ledger_sequence`, `audit_events`, `audit_chain_head` |
| `V4` | `triggers/postgresql/V4__immutability_triggers.sql` | `BEFORE UPDATE OR DELETE` triggers on `ledger_entries`, `audit_events` |
| `V5` | `V5__milestone5_outbox_and_processed_events.sql` | `outbox_events`, `processed_events`, `consumer_failure_logs` |
| `V6` | `V6__milestone6_snapshots_and_watermark.sql` | `financial_snapshots`, `snapshot_balances` |
| `V7` | `triggers/postgresql/V7__snapshot_immutability_triggers.sql` | Immutability trigger on `snapshot_balances` |
| `V8` | `V8__milestone7_auditor_and_anchoring.sql` | `auditor_assignments`, `audit_reviews`, `audit_evidence`, `audit_checkpoints`, `external_anchors` |
| `V9` | `triggers/postgresql/V9__auditor_and_snapshot_review_triggers.sql` | Immutability on `audit_reviews`, `audit_evidence`, financial columns & terminal review state on `financial_snapshots` |
| `V10` | `V10__milestone8_bank_attestations.sql` | `bank_trusted_keys`, `bank_attestations` |
| `V11` | `V11__milestone9_merkle_sum_tree.sql` | `merkle_trees`, `merkle_nodes`, `merkle_leaves` |
| `V12` | `triggers/postgresql/V12__merkle_immutability_triggers.sql` | Immutability triggers on `merkle_nodes`, `merkle_leaves` |
| `V13` | `V13__milestone10_zk_proofs.sql` | `circuit_versions`, `proof_records`, `proof_verifications` |
| `V14` | `triggers/postgresql/V14__proof_immutability_triggers.sql` | Immutability triggers on `proof_records`, `proof_verifications` |
| `V15` | `V15__overhaul_security_provisioning_and_integrity.sql` | `staff_invitations`, user security flags, FKs for `approved_review_id` & Merkle child links |
| `V16` | `V16__section16_hardening_key_lifecycle_indexes_and_security.sql` | `token_version`, brute-force lockout columns, `bank_trusted_keys` lifecycle columns, `proof_records.vkey_sha256`, `consumer_failure_logs.resolved*`, performance indexes |
| `V17` | `V17__enterprise_hardening_constraints_and_outbox.sql` | `proof_verifications.vkey_sha256`, FKs (`fk_proof_verifications_snapshot`, `fk_audit_checkpoints_event`), status/sha checks, `outbox_events` claim lease columns (`claim_token`, `claimed_until`) |
| `V18` | `triggers/postgresql/V18__enterprise_immutability_triggers.sql` | Partial unique index `uk_bank_attestations_one_accepted_per_snapshot`, `merkle_trees` immutability, delete-prohibition on keys/checkpoints/anchors |

## 2. Core Concurrency & Indexing Highlights
- **Row-Level Pessimistic Locking (`SELECT ... FOR UPDATE`):**
  - `accounts` & `ledger_accounts` acquired in sorted UUID order (`findAllByIdInOrderByIdAscForUpdate`) during transfers, reversals, and account closures to eliminate AB/BA deadlocks.
  - System asset account `BANK_CASH_INR` locked during `SnapshotServiceImpl.generateSnapshot` (`findByAccountTypeAndCurrencyAndOwnerAccountIsNullForUpdate`) and during deposits/withdrawals/transfers (`lockLedgerAccountsInDeterministicOrder`) so concurrent transactions cannot skew `ledger_watermark`.
  - `audit_chain_head` singleton locked (`findSingletonForUpdate`) to assign strictly contiguous SHA-256 `sequence_number` values.
  - `users` & `staff_invitations` locked during authentication brute-force tracking & single-use staff token activation.
- **Composite Indexes (`V16`/`V17`):**
  - `idx_ledger_entries_acc_side_seq (ledger_account_id, entry_side, ledger_sequence)`
  - `idx_ledger_entries_curr_seq (currency, ledger_sequence)`
  - `idx_transactions_status_created`, `idx_transactions_type_status_created`
  - `idx_outbox_claim_poll (status, next_attempt_at, claimed_until)`
