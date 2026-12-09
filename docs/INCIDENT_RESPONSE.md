# Solvexa Security & Operational Incident Response Playbook

## 1. Suspected Bank Signing Key Compromise
1. **Immediate Action (Admin Console -> Solvency & Proofs, or API):** Invoke `POST /api/v1/attestations/keys/{keyId}/compromise?reason=...`.
2. **Automated Blast-Radius Containment:** Key transitions to `COMPROMISED`, all active `ACCEPTED` attestations issued by that key are immediately marked `REVOKED`, and historical/new ZK proof verifications referencing that key return `MISSING_ATTESTATION`.
3. **Recovery:** Register & activate replacement public key via custodian provisioning (`rotateTrustedKey`), obtain freshly signed reserve attestation, anchor if required, and re-run proof generation.

## 2. Ledger Discrepancy or Audit Hash-Chain Break
1. **Detection:** Automated scheduler / `/api/v1/admin/system-health` or `/api/v1/audit/verify` flags `auditChainValid=false` or `debitsEqualCredits=false`.
2. **Containment:** Freeze affected customer accounts (`PUT /api/v1/admin/accounts/{id}/status`), halt snapshot promotion, capture latest external audit checkpoint (`GET /api/v1/anchors/audit-checkpoints`), and isolate Postgres logs by `X-Request-Id`.
3. **Correction:** Never mutate `ledger_entries` or `audit_events`; post compensating double-entry adjustments via `/api/v1/admin/ledger/reversals`.

## 3. Kafka Dead-Letter / Outbox Backlog
1. Inspect `outbox_events` (`FAILED` count) and `consumer_failure_logs` (`resolved=false`).
2. Fix transient broker/consumer faults; mark investigated DLT entries via `ConsumerFailureLog.markResolved()` after verifying idempotent replay in `processed_events`.
