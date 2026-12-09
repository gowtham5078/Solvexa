# Solvexa Threat Model & Trust Boundaries

## 1. System Assets & Critical Security Properties
1. **Customer Ledger Balances (`ledger_entries`):** Double-entry completeness ($\sum \text{Debits} = \sum \text{Credits}$) and non-negative customer liability invariant.
2. **Confidentiality of Customer Balances:** Neither public verifiers nor external auditors may learn individual customer balances from snapshots, Merkle proofs, or ZK public signals.
3. **Solvency Claim Soundness:** A proof marked `VERIFIED_SOLVENT` must cryptographically establish $\text{attestedAssetsMinor} \ge \text{totalLiabilitiesMinor}$ bound to the exact snapshot, Merkle root sum, and active bank attestation digest.
4. **Tamper-Evident Auditability:** Append-only hash chains and PostgreSQL triggers prevent silent historical rewriting.

## 2. Explicit Trust Boundaries (Honest Engineering Disclosure)
| Component / Boundary | What Is Cryptographically Proven | Residual Trust Assumption / Limitation |
|---|---|---|
| **Bank Asset Attestation (Ed25519)** | Proves the payload (`institution`, `snapshotId`, `assetAmountMinor`, `currency`, `available`, `accountScope`, `issuedAt`, `expiresAt`, `keyId`) was signed by the registered holder of the active Ed25519 key and has not been revoked/compromised. | Does **not** independently audit the bank's core banking ledger; a bank/custodian could sign an inaccurate asset balance or encumbered funds unless paired with live open-banking API/auditor bank-statement reconciliation. `bank-simulator` is explicitly a test/dev signer. |
| **ZK Prover Input Validation (`ZkProofServiceImpl`)** | Inside R1CS (`solvency.circom`), constraints enforce leaf commitments, 62-bit non-negative balance range (`Num2Bits(62)`), bottom-up Poseidon MST reconstruction, sum equality, $assets \ge liabilities$, and `bindingHash`. | Ed25519 signature verification occurs in the Java backend (`KeyCustodyService` / `BankAttestationServiceImpl`) before passing `attestedAssetsMinor` and `attestationDigestField` to Circom—signature verification is **not** performed inside the SNARK circuit. |
| **WORM Anchor Store (`ExternalAnchorClient`)** | Uses `CREATE_NEW` atomic write semantics in local dev (`LocalWormExternalAnchorClient`), computing deterministic SHA-256 receipts (`merkle-anchor-*.json`, `checkpoint-*.json`). | Local disk files can still be deleted or replaced by a host OS root user with host filesystem access. True compliance immutability requires external Object Lock storage (`aws_s3_bucket_object_lock_configuration` in `infra/terraform/main.tf`). |
| **Key Custody (`KeyCustodyService`)** | Only public keys (`X.509 SPKI`) are persisted in `bank_trusted_keys`; private keys never enter the database. | Development verifier uses `LocalDevelopmentKeyCustodyService`; AWS KMS / HSM adapter should be bound for regulated production signing/verification attestation workflows. |

## 3. STRIDE Threat Mitigation Summary
- **Spoofing:** Short-lived JWTs + `token_version` invalidation + Redis `jti` blocklist + right-to-left `X-Forwarded-For` proxy resolution + `Ed25519AttestationCrypto`.
- **Tampering:** PostgreSQL `BEFORE UPDATE OR DELETE` immutability triggers (`V4`, `V7`, `V9`, `V12`, `V14`, `V18`) on `ledger_entries`, `audit_events`, `merkle_trees`, `merkle_nodes`, `merkle_leaves`, `proof_records`, `proof_verifications`, `audit_reviews`, `audit_evidence`; SHA-256 hash chaining + `CircuitVersion.vkeySha256` pinning.
- **Repudiation:** All sensitive operations record correlated (`X-Request-Id`) append-only audit events (`sequence_number`, `previous_hash`, `event_hash`).
- **Information Disclosure:** Auditor `SnapshotResponse` redaction (`balances = []`), Merkle Level-0 leaf balance masking, blocked ledger entry access for `AUDITOR`, generic login errors (`DUMMY_PASSWORD_HASH` timing equalization), sanitized API errors (`server.error.include-stacktrace: never`).
- **Denial of Service:** Redis + bounded JVM fixed-window rate limits, Hikari pool limits, bounded `NodeZkEngineClient` process timeouts (`45s`) & output caps (`10 MB`), async ZK proof execution queue, batched `AuditServiceImpl.verifyHashChain()` (500/page).
- **Elevation of Privilege:** Server-side `@PreAuthorize`, forced `mustChangePassword` filter block, separated read-only `AUDITOR` permissions vs `ADMIN`, non-root container UIDs.
