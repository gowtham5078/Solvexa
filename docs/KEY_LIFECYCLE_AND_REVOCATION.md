# Solvexa Key Lifecycle, Rotation, Compromise & Historical Verification Policy

This document specifies the bank signing key lifecycle model, rotation and compromise workflows, attestation validation rules, and historical zero-knowledge proof verification policy implemented in Solvexa.

---

## 1. Key States (`BankKeyStatus`)

Implemented in [`BankKeyStatus.java`](../backend/src/main/java/com/veriledger/attestation/entity/BankKeyStatus.java) and [`BankTrustedKey.java`](../backend/src/main/java/com/veriledger/attestation/entity/BankTrustedKey.java), backed by Flyway migration [`V16__section16_hardening_key_lifecycle_indexes_and_security.sql`](../backend/src/main/resources/db/migration/V16__section16_hardening_key_lifecycle_indexes_and_security.sql):

| State | Meaning | New Attestations Allowed? | Historical Proof Re-Verification Allowed? |
|---|---|---|---|
| `PENDING` | Registered key whose `validFrom` is still in the future | No | No |
| `ACTIVE` | Within `[validFrom, validUntil]`, not rotated/revoked/compromised | Yes | Yes |
| `EXPIRED` | Current timestamp exceeded `validUntil` | No | Depends on status at verification (`effectiveStatusAt(now)` returns `EXPIRED`, causing `MISSING_ATTESTATION` unless a fresh active attestation is submitted) |
| `SUPERSEDED` | Routinely rotated to a newer replacement key (`replacementKeyId`) | **No** (HTTP `422`) | **Yes**, provided `issuedAt` fell within `[validFrom, validUntil]` |
| `REVOKED` | Administratively revoked (`revoked = true`); `ACCEPTED` attestations under this key are revoked | **No** (`422`) | **No** (`VerificationOutcome.MISSING_ATTESTATION`) |
| `COMPROMISED` | Security compromise declared (`revoked = true`); `ACCEPTED` attestations under this key are retroactively revoked | **No** (`422`) | **No** (`VerificationOutcome.MISSING_ATTESTATION`) |

---

## 2. Cryptographic Format & Validation

- **Signature Algorithm:** `Ed25519` (stored as `algorithm = "Ed25519"`, X.509 SPKI Base64 public key validated upfront via `Ed25519AttestationCrypto.decodeSpkiPublicKey(...)`).
- **Canonical Signed Payload:** Constructed deterministically by `Ed25519AttestationCrypto.canonicalPayload(...)` covering `institution`, `snapshotId`, `assetAmountMinor`, `currency`, `available`, `accountScope`, `issuedAt`, `expiresAt`, and `keyId`, hashed via SHA-256 into `attestationDigest`.
- **Freshness & Anti-Replay Checks (`BankAttestationServiceImpl.validateAttestationRules`):**
  1. Target snapshot must be `COMPLETED`, reconciled (`reconciliationPassed = true`), and `APPROVED` or `ELIGIBLE_FOR_PROOF`.
  2. Snapshot currency must equal attestation currency and `accountScope` must match `POOLED_CUSTOMER_TRUST_<CURRENCY>`.
  3. `available == true`, `expiresAt > issuedAt`, `expiresAt > now`, `issuedAt <= now + 60s` clock skew, and `issuedAt >= snapshot.cutoffTime - 24h`.
  4. Duplicate/revoked `attestationDigest` replay is rejected.
  5. Key must match `institution`, have effective status `ACTIVE`, and cover `issuedAt` within `[validFrom, validUntil]`.
  6. Ed25519 signature verification must succeed; rejected attempts are persisted separately (`PROPAGATION_REQUIRES_NEW`) as `REJECTED` attestations and audited (`BANK_ATTESTATION_REJECTED`).

---

## 3. Lifecycle Endpoints & Operational Workflows

Implemented in [`BankAttestationController.java`](../backend/src/main/java/com/veriledger/attestation/controller/BankAttestationController.java) and [`BankAttestationServiceImpl.java`](../backend/src/main/java/com/veriledger/attestation/service/BankAttestationServiceImpl.java):

| Operation | Endpoint | Role | Behavior |
|---|---|---|---|
| **Register Trusted Key** | `POST /api/v1/attestations/keys` | `ADMIN` | Validates unique `keyId`, `validUntil > validFrom`, and Ed25519 SPKI encoding; sets `ACTIVE` or `PENDING`; logs `BANK_KEY_REGISTERED`. |
| **List Trusted Keys** | `GET /api/v1/attestations/keys` | `ADMIN`, `AUDITOR` | Returns key status, `algorithm`, `validFrom`, `validUntil`, `replacementKeyId`, `lastUsedAt`, and revocation metadata. |
| **Routine Key Rotation** | `POST /api/v1/attestations/keys/{keyId}/rotate` | `ADMIN` | Creates successor key `newKeyId` under the same `institution`, marks old key `SUPERSEDED` with `replacementKeyId = newKeyId`, logs `BANK_KEY_ROTATED`. Fails with `409 CONFLICT` if the existing key is already `REVOKED` or `COMPROMISED`. |
| **Administrative Revocation** | `POST /api/v1/attestations/keys/{keyId}/revoke` | `ADMIN` | Marks key `REVOKED`, revokes all `ACCEPTED` attestations signed by `keyId`, logs `BANK_KEY_REVOKED`. |
| **Key Compromise Declaration** | `POST /api/v1/attestations/keys/{keyId}/compromise` | `ADMIN` | Marks key `COMPROMISED`, retroactively revokes all `ACCEPTED` attestations signed by `keyId`, logs `BANK_KEY_COMPROMISED`. |

---

## 4. Historical Solvency Proof Verification Policy

In [`ZkProofServiceImpl.java`](../backend/src/main/java/com/veriledger/proof/service/ZkProofServiceImpl.java):

- **Routine Rotation (`SUPERSEDED`):** Re-verifying a historical proof whose attestation was signed by a routinely rotated (`SUPERSEDED`) key succeeds (`VERIFIED_SOLVENT` / `VERIFIED_NOT_SOLVENT`) when `issuedAt` lies within the key's `[validFrom, validUntil]` window, the attestation itself is still `ACCEPTED`, `available = true`, and not expired (`expiresAt > now`). The verification detail appends: `[Historical verification under rotated SUPERSEDED key <keyId>]`.
- **Compromise / Revocation (`COMPROMISED` / `REVOKED`):** All `ACCEPTED` attestations signed by that key are immediately moved to `AttestationStatus.REVOKED`, and any subsequent proof verification against that key fails with `VerificationOutcome.MISSING_ATTESTATION` and `solvent = false`.

---

## 5. Automated Verification & Remaining Production Gaps

- **Automated Verification (`Section16HardeningAndBenchmarkTest.bankKeyLifecycleRotationCompromiseAndHistoricalPolicyWorkEndToEnd`):**
  Verified registration of `ACTIVE` and pre-expired (`EXPIRED`) keys, rejection (`422`) of corrupted Ed25519 signatures, acceptance (`201`) of valid attestations, `SOLVENCY_MST_D4_V1` proof generation (`VERIFIED_SOLVENT`), routine key rotation (`sec16-key-a` -> `sec16-key-b` / `SUPERSEDED`), continuing historical proof validity under `SUPERSEDED`, rejection (`422`) of new attestations under `SUPERSEDED`, and retroactive invalidation (`MISSING_ATTESTATION`, `solvent: false`) once `sec16-key-a` is marked `COMPROMISED`.
- **Remaining Operational Gap:** Key issuance and signing in local/dev environments rely on [`bank-simulator`](../bank-simulator/src/server.mjs) (ephemeral in-memory Ed25519 keypair, no HSM/KMS hardware backing or bank mTLS client authentication). Production deployment requires an institutional custody adapter backed by Cloud KMS/HSM and automated key-rotation ceremony tooling.
