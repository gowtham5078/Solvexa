# Solvexa Zero-Knowledge Proof Scalability Report

This report evaluates constraint scaling, proof generation performance, and architectural requirements for scaling Solvexa's Groth16 BN254 solvency circuit ([`solvency.circom`](../zk-engine/circuits/solvency.circom)) beyond its current 16-leaf capacity.

---

## 1. Current Circuit Architecture (`SOLVENCY_MST_D4_V1`)

The compiled production/dev circuit instantiates `SolvencyProof(4)`:
- **Protocol & Curve:** Groth16 over `BN254` (`bn128`), Poseidon-5 hash commitments, and `Num2Bits(62)` / `GreaterEqThan(62)` arithmetic range constraints.
- **Public Signals (7 total):** `[solvent, bindingHash, merkleRoot, totalLiabilitiesMinor, attestedAssetsMinor, snapshotIdField, attestationDigestField]`.
- **Leaf Model:** All `2^depth` customer leaves, balances, salts, and `isCustomer` flags are supplied inside a single monolithic circuit witness.
- **Backend Pinning:** `ProofRecord.vkeySha256` pins `CircuitVersion.vkeySha256` (`f5d6d730bc78fb0c9df5b94eff52b9865ba5414afa061986eeae143d9323ffa6` for `SOLVENCY_MST_D4_V1`).

---

## 2. Measured Multi-Depth Circom / Groth16 Benchmark

Measured via [`zk-engine/scripts/benchmark.mjs`](../zk-engine/scripts/benchmark.mjs) across parameterized tree depths `4`, `5`, and `6`:

| Tree Depth | Max Leaves | Private Inputs | Public Signals | R1CS Constraints | Variables | Min PoT Degree ($2^k$) | WASM Size (KB) | Compile Time (ms) | Witness Gen (ms) | Groth16 Prove (ms) | Verify (ms) | `.zkey` Size (MB) | RSS (MB) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 4 | 16 | 64 | 7 | 28,901 | 28,916 | $2^{15}$ | 2,244.91 | 1,900 | 142 | 1,709 | 27 | 11.89 | 721.77 |
| 5 | 32 | 128 | 7 | 56,709 | 56,740 | $2^{16}$ | 2,353.65 | 2,939 | 222 | *—* | *—* | *—* | 711.29 |
| 6 | 64 | 256 | 7 | 112,325 | 112,388 | $2^{17}$ | 2,571.05 | 3,532 | 272 | *—* | *—* | *—* | 477.32 |

*Note: `depth = 4` Groth16 prove/verify used the checked-in `solvency_final.zkey` / `verification_key.json` (`proofValid: true`). Depths `5` and `6` measured real `circom --r1cs --wasm` compilation, R1CS analysis, and WASM witness calculation (`snarkjs.wtns.calculate`); Phase-2 proving at depth $\ge 5$ requires precomputed Powers of Tau files $\ge 2^{16}$ and $\ge 2^{17}$.*

---

## 3. Scaling Constraints & Bottleneck Analysis

1. **Linear Constraint Growth ($\approx 1,738$ constraints per leaf):**
   - Each leaf incurs one `Num2Bits(62)` range check, one `Poseidon(5)` leaf hash, padding multiplexers, and ~1 `Poseidon(5)` internal merge node.
   - Moving from `16` leaves to `10,000`–`16,384` leaves (depth `14`) inside a **single monolithic circuit** requires roughly **~28–30 million R1CS constraints**, exceeding standard browser/Node WASM memory limits and requiring massive $2^{25}$ Powers-of-Tau artifacts.
2. **Range-Check Soundness Limit ($2^{62} - 1$):**
   - All individual balances, aggregated liabilities, and bank asset attestations are range-constrained to 62-bit non-negative integers ($[0, 4.61 \times 10^{18} - 1]$), aligned with `MerkleSumTreeServiceImpl.MAX_CIRCUIT_AMOUNT_MINOR = (1L << 62) - 1`. This precludes finite-field negative wraparound inside `BN254`.
3. **Dynamic Java Merkle vs. Fixed Depth-4 Prover Mismatch:**
   - While `MerkleSumTreeServiceImpl` already builds arbitrary power-of-two trees (benchmarked up to `16,384` leaves / depth `14` at 10,000 accounts), end-to-end ZK proving in `ZkProofServiceImpl` can only prove snapshots with `<= 16` leaves (`SOLVENCY_MST_D4_V1`).

---

## 4. Recommended Scaling Architecture for Production (`10,000+` Accounts)

To scale Groth16 verification to arbitrary customer counts without monolithic multi-million-constraint circuits:

1. **Immediate Tier — Configurable Fixed-Depth Subtree Batch Circuit (`depth = 6` or `depth = 8`):**
   - Partition a large snapshot's bottom-up Poseidon tree at height `h` into `M` fixed-capacity subtrees (e.g., `256` leaves per subtree -> ~445k constraints per subtree batch proof), proving each subtree's partial sum (`subtreeSum`) and `subtreeRoot` in parallel worker jobs (`Executor` / queue).
   - Add an aggregation circuit verifying the top tree connecting the `M` `(subtreeRoot, subtreeSum)` commitments to `(merkleRoot, totalLiabilitiesMinor)` and `attestedAssetsMinor >= totalLiabilitiesMinor`.
2. **Next-Generation Tier — Proof Aggregation / IVC Recursion (`Halo2` / `Nova` / `SP1`):**
   - Fold leaf/subtree commitments incrementally with constant verification cost, avoiding multi-party circuit-specific `.zkey` regeneration whenever maximum customer capacity grows.
3. **Production Ceremony Requirement:**
   - Any compiled circuit revision requires a verifiable multi-party Powers-of-Tau + Phase-2 MPC ceremony before publishing `verification_key.json` and registering `CircuitVersion.vkeySha256`.
