# Solvexa Cryptographic Security & Trust-Boundary Review

This document analyzes the security guarantees, adversarial boundaries, and unresolved operational constraints across Solvexa's bank asset attestations, Merkle Sum Tree commitments, Groth16 zero-knowledge proof verifier, external anchoring, and audit immutability.

---

## 1. Bank Attestation Authenticity & Trust Boundary

### Implemented Controls
- **Ed25519 Signature Verification:** `BankAttestationServiceImpl` verifies Ed25519 signatures against pre-registered X.509 SPKI public keys (`BankTrustedKey`) over a canonical pipe-delimited string binding `institution`, `snapshotId`, `assetAmountMinor`, `currency`, `available`, `accountScope`, `issuedAt`, `expiresAt`, and `keyId` (`Ed25519AttestationCrypto`).
- **Anti-Replay & Scope Checks:** Checks `POOLED_CUSTOMER_TRUST_<CURRENCY>` scope match, `available == true`, `expiresAt > now`, `60s` max future clock skew, 24-hour staleness limit relative to `snapshot.cutoffTime`, duplicate revocation check (`existsByAttestationDigestAndStatus(..., REVOKED)`), and strict `BankKeyStatus` enforcement (`ACTIVE` required at submission; `SUPERSEDED`/`REVOKED`/`COMPROMISED`/`EXPIRED`/`PENDING` rejected).
- **Tamper Evidence:** Rejected attestation submissions are persisted in a separate `PROPAGATION_REQUIRES_NEW` transaction (`AttestationStatus.REJECTED`) and written to the hash-chained `audit_events` log (`BANK_ATTESTATION_REJECTED`).

### Residual Trust Boundary
- **Simulated Origin (`bank-simulator`):** [`bank-simulator/src/server.mjs`](../bank-simulator/src/server.mjs) generates an ephemeral Ed25519 keypair in memory (`BANK_KEY_ID=bank-key-01`, no persistent keystore, HSM, mTLS client auth, or live bank API connection). In production, `bank-simulator` must be replaced by an authenticated institutional bank custody integration.
- **Signature Verification Outside Circom:** `solvency.circom` verifies `Poseidon(5)` over `[merkleRoot, snapshotIdField, attestedAssetsMinor, totalLiabilitiesMinor, attestationDigestField]`, while Ed25519 verification executes inside Java (`BankAttestationServiceImpl`). A verifier therefore trusts that the Java backend/PostgreSQL record for `BankAttestation` has not been forged prior to proof evaluation.

---

## 2. Zero-Knowledge Solvency Circuit Soundness & Key Pinning

### Soundness Properties (`zk-engine/circuits/solvency.circom`)
- **Non-Negative 62-Bit Range Constraints:** `Num2Bits(62)` constrains `attestedAssetsMinor`, `totalLiabilitiesMinor`, every `leafBalance[i]`, and `marginAbs` (`surplusTerm + deficitTerm`). Because BN254 scalar field modulus $p \approx 2^{254}$, restricting amounts to $[0, 2^{62} - 1]$ prevents negative-balance wraparound attacks (where $p - 100$ would otherwise masquerade as a positive sum canceling liabilities). Java enforces the matching `MAX_CIRCUIT_AMOUNT_MINOR = (1L << 62) - 1` bound in `MerkleSumTreeServiceImpl`.
- **Padding Integrity:** `isCustomer[i] * (1 - isCustomer[i]) === 0` and `(1 - isCustomer[i]) * leafBalance[i] === 0` guarantee padded leaves cannot inject phantom assets or liabilities, and padded hashes use domain separator `Poseidon(2, snapshotIdField, 0, 0, 0)` distinct from customer leaves (`tag = 1`) and internal sum nodes (`tag = 3`).
- **Binding Commitment:** Public signal `bindingHash` (`publicSignals[1]`) cryptographically binds `(merkleRoot, snapshotIdField, attestedAssetsMinor, totalLiabilitiesMinor, attestationDigestField)` inside the SNARK.

### Verification Hardening Implemented (`ZkProofServiceImpl`)
- **Verification Key SHA-256 Pinning:** `ProofRecord` stores `vkeySha256` (added in `V16`) copied from `CircuitVersion.vkeySha256` (currently `f5d6d730bc78fb0c9df5b94eff52b9865ba5414afa061986eeae143d9323ffa6` for `SOLVENCY_MST_D4_V1`). During re-verification, `ZkProofServiceImpl.evaluateAndPersistVerification` verifies both active `(circuitVersion, vkeyVersion)` match and exact `vkeySha256` digest equality, returning `VerificationOutcome.INVALID_PROOF` on mismatch.
- **Public-Signal Consistency:** Re-verifies 7-element `publicSignals` vector against DB-committed `merkleRoot`, `totalLiabilitiesMinor`, `snapshotIdField`, `attestedAssetsMinor`, `attestationDigestField`, AND asserts `("1".equals(publicSignals.get(0))) == (attestedAssetsMinor >= totalLiabilitiesMinor)`.
- **Safe External Engine Execution:** `NodeZkEngineClient` sanitizes subprocess error output before logging/returning exceptions.

### Residual Cryptographic Risks
- **Single-Party Trusted Setup (`solvency_final.zkey`):** The checked-in Groth16 proving/verification keys (`SOLVENCY_MST_D4_V1`) were compiled via a single-party development ceremony (`compile.mjs`), NOT a multi-party Powers-of-Tau + Phase-2 MPC ceremony. If toxic waste from the ceremony existed, forged proofs could be constructed. Production deployment requires a verifiable multi-party MPC ceremony before publishing `verification_key.json`.
- **Hardcoded Depth-4 Circuit Limit:** Only `SolvencyProof(4)` (`16` leaves max) has compiled `.wasm`/`.zkey`/`verification_key.json` artifacts. Snapshots exceeding 16 customer accounts cannot generate a single-tree Groth16 proof with the current circuit (see [`ZK_SCALABILITY_REPORT.md`](./ZK_SCALABILITY_REPORT.md)).

---

## 3. WORM External Anchoring & Audit Immutability Analysis

### Current Implementation (`AnchoringServiceImpl` & `LocalWormExternalAnchorClient`)
- `AnchoringServiceImpl` writes SHA-256-digested JSON records for both latest hash-chain checkpoints (`checkpoint-<code >.json`) and Merkle root commitments (`merkle-anchor-<snapshotId>.json`).
- [`LocalWormExternalAnchorClient.java`](../backend/src/main/java/com/veriledger/anchoring/store/LocalWormExternalAnchorClient.java) writes files using `StandardOpenOption.CREATE_NEW` into `app.anchoring.store-dir` (`./data/external-anchors` in `docker-compose.yml` or `${user.home}/.veriledger-external-anchors`).

### Critical Gaps in WORM & Database Immutability
1. **No Hardware/Cloud WORM Compliance Lock:** `CREATE_NEW` only blocks accidental overwrite via the same file path in `LocalWormExternalAnchorClient`. An operator with host filesystem or container volume access can modify or delete anchored JSON files on disk. Production requires **S3 Object Lock (Governance/Compliance Mode)**, Azure Immutable Blob Storage, or public timestamping / blockchain anchoring.
2. **PostgreSQL Trigger Enforcement Exists, But Runtime DB Role Is Owner:** Flyway loads [`db/triggers/postgresql/`](../backend/src/main/resources/db/triggers/postgresql/V4__immutability_triggers.sql) (`V4`, `V7`, `V9`, `V12`, `V14`), installing `BEFORE UPDATE OR DELETE` triggers on `ledger_entries`, `audit_events`, completed `financial_transactions`, snapshots, Merkle trees, and proofs, plus `REVOKE UPDATE, DELETE ... FROM PUBLIC`. However, [`docker-compose.yml`](../docker-compose.yml) sets `POSTGRES_USER` (`veriledger_app`) as the database superuser/owner, so someone holding runtime DB credentials can still disable/drop triggers or alter `session_replication_role`.
   - **Mitigation Provided Today:** Periodic SHA-256 chain validation (`AuditChainVerificationScheduler` + `veriledger_audit_chain_valid` Prometheus gauge) plus comparison against `audit_checkpoints` / `external_anchors` detects tampering retroactively.
   - **Required for Production:** Split PostgreSQL privileges into a non-superuser runtime app role (`SELECT`, `INSERT`, controlled `UPDATE` only on mutable workflow tables — never owner of `ledger_entries` / `audit_events`) separate from the Flyway migration owner, and ship anchors off-host to immutable WORM storage.
