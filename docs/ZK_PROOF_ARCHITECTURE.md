# Solvexa Zero-Knowledge Proof Engine (`SOLVENCY_MST_D4_V1`)

## 1. Cryptographic Pipeline Overview
1. **Eligibility Validation (`ZkProofServiceImpl`):** Requires reconciled `COMPLETED` snapshot with `reviewStatus` in `{APPROVED, ELIGIBLE_FOR_PROOF}` (not superseded), matching `MerkleTree` dimensions, valid read-only WORM anchor verification (`checkSnapshotMerkleAnchor`), and an `ACCEPTED` non-expired bank attestation signed by a currently `ACTIVE` trusted key (`effectiveStatusAt(now) == ACTIVE`).
2. **Proving (`NodeZkEngineClient`):** Invokes isolated Node.js (`scripts/prove.mjs`, `45s` timeout, `10 MB` stdio bound) executing `snarkjs.groth16.fullProve` over `solvency.circom` (`28,901` R1CS constraints on `BN254`).
3. **Self-Verification Before Storage:** Every generated proof is verified immediately against `CircuitVersion.verificationKeyJson` before persisting immutable `ProofRecord` (`vkey_sha256` pinned) and initial `ProofVerification`.
4. **Independent Verification (`verifyProofById` / `verifySubmittedProof`):** Enforces `vkey_sha256` pinning, Groth16 math check, public input binding to `snapshotIdField`, `merkleRoot`, `totalLiabilitiesMinor`, `attestedAssetsMinor`, `attestationDigestField`, non-stale snapshot status, WORM anchor agreement, and key lifecycle status (`ACTIVE` or historical `SUPERSEDED` valid at `issuedAt`, never `COMPROMISED`/`REVOKED`).

## 2. Key Governance (`CircuitRegistryInitializer`)
- Startup verifies `circuit_metadata.json` against `circuit_versions` (`vkey_sha256`).
- If historical `proof_records` already depend on an existing `CircuitVersion` + `vkey_sha256`, startup refuses to overwrite the key in place (`IllegalStateException`), requiring an explicit `circuitVersion` / `vkeyVersion` bump.

## 3. Scaling Constraints & Roadmap
Current proving capacity fits `<= 16` customer leaves (`depth = 4`, `28,901` constraints under $2^{15}$ Powers of Tau). Scaling to larger pools requires hierarchical subtree batching (`depth = 4` chunks + aggregation) or recursive IVC (`Halo2`/`Nova`). See [ZK_SCALABILITY_REPORT.md](./ZK_SCALABILITY_REPORT.md).
