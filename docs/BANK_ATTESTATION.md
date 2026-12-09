# Solvexa Bank Attestation & Signing Key Lifecycle

## 1. Ed25519 Signed Canonical Attestation Schema
Signed over canonical pipe-delimited string (`Ed25519AttestationCrypto.canonicalPayload`):
`institution|snapshotId|assetAmountMinor|currency|available|accountScope|issuedAtEpochMs|expiresAtEpochMs|keyId`

- Accepted `accountScope` must match `POOLED_CUSTOMER_TRUST_{CURRENCY}`.
- `available` must be `true`; `expiresAt` must exceed `now`; `issuedAt` must satisfy $\text{cutoff} - 24\text{h} \le \text{issuedAt} \le \text{now} + 60\text{s}$.
- Only **one** `ACCEPTED` attestation per `snapshot_id` may be active (`uk_bank_attestations_one_accepted_per_snapshot` in PostgreSQL `V18`). Submitting a new valid attestation supersedes the prior one.

## 2. Signing Key Lifecycle (`BankTrustedKey` + `KeyCustodyService`)
States supported (`chk_bank_trusted_keys_status`): `PENDING`, `ACTIVE`, `EXPIRED`, `REVOKED`, `COMPROMISED`, `SUPERSEDED`.
- **Registration (`POST /api/v1/attestations/keys`):** `ADMIN` only; validates X.509 SPKI Ed25519 key via `KeyCustodyService`. Private keys never enter Solvexa.
- **Rotation (`POST /api/v1/attestations/keys/{keyId}/rotate`):** Marks old key `SUPERSEDED` pointing to `replacementKeyId` and activates replacement key. New attestations with `SUPERSEDED` keys are rejected (`422`), while historical proof verifications issued inside the key's validity window remain verifiable with an explicit audit note.
- **Revocation / Compromise (`.../revoke`, `.../compromise`):** Immediately revokes all `ACCEPTED` attestations signed by that key and causes historical/current ZK proof verification to return `MISSING_ATTESTATION`.
- **Dev vs Production Custody:** `LocalDevelopmentKeyCustodyService` performs JVM Ed25519 verification; AWS KMS key-pair custody is modeled cleanly behind `KeyCustodyService` + `infra/terraform/main.tf`.
