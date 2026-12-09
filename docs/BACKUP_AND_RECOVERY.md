# Solvexa Backup, Recovery & Continuity Runbook

## 1. Recovery Objectives (RPO / RTO Targets)
| Tier / System | Target RPO | Target RTO | Mechanism |
|---|---|---|---|
| **PostgreSQL Financial Ledger & Snapshots** | $\le 5$ minutes | $\le 30$ minutes | Multi-AZ standby failover + automated RDS snapshots & PITR (`35`-day WAL retention in `prod.tfvars`) |
| **External WORM Anchors & Checkpoints** | $0$ (sync write) | $\le 15$ minutes | Replicated S3 Object Lock (`COMPLIANCE` mode) in AWS prod; persistent `veriledger_anchors` volume in Compose |
| **Redis Control Plane (Cache / Rate Limit / Jobs)** | Ephemeral ($N/A$) | $\le 2$ minutes | Non-authoritative; cold restart automatically reconstructs from PostgreSQL / bounded JVM fallback |
| **ZK Proving Keys & Circuit Artifacts** | Immutable artifacts | $\le 5$ minutes | Versioned immutable artifacts pinned by `vkey_sha256` (`circuit_versions`) |

## 2. Backup & Restore Verification Steps
1. **PostgreSQL:** Verify PITR snapshots weekly into an isolated staging clone and run `GET /api/v1/audit/verify` + `GET /api/v1/admin/ledger/reconcile?currency=INR` to assert $100\%$ hash-chain and debit/credit integrity.
2. **External Anchor Parity:** Run `GET /api/v1/anchors/audit-checkpoints/{id}/verify` and `GET /api/v1/anchors/merkle-roots/{snapshotId}/verify` after any storage restore to verify SHA-256 digest alignment with persisted ledger snapshots.
