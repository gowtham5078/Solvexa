# Solvexa Poseidon Merkle Sum Tree Architecture

## 1. Domain-Separated Poseidon Construction (`BN254`)
`PoseidonBn254` uses BN254 `t=6` Poseidon-5 constants (`poseidon_constants_t6.json`) matching `circomlib` (`zk-engine/circuits/solvency.circom`):
- **Active Customer Leaf (`tag = 1`):**
  $$\text{Hash} = \text{Poseidon}_5(1, \text{snapshotIdField}, \text{accountField}, \text{balanceMinor}, \text{salt})$$
- **Empty / Padding Leaf (`tag = 2`, $\text{balanceMinor} = 0$):**
  $$\text{Hash} = \text{Poseidon}_5(2, \text{snapshotIdField}, 0, 0, 0)$$
- **Internal Parent Sum Node (`tag = 3`):**
  $$\text{Hash} = \text{Poseidon}_5(3, \text{leftHash}, \text{leftSum}, \text{rightHash}, \text{rightSum}), \quad \text{parentSum} = \text{leftSum} + \text{rightSum}$$

## 2. Structural & Security Safeguards
- **Deterministic Ordering:** Accounts are sorted by `account_number ASC`, padded to power-of-two capacity (`min = 16`).
- **62-Bit Range Bounds:** `MerkleSumTreeServiceImpl` rejects leaf balances or aggregate node sums exceeding `MAX_CIRCUIT_AMOUNT_MINOR = (1L << 62) - 1`, using `Math.addExact` to guarantee alignment with Circom `Num2Bits(62)`.
- **Privacy Redaction:** `getTreeStructure` masks Level-0 `nodeSumMinor` (`sumRedacted = true`) when called by `Role.AUDITOR`; `getCustomerInclusionProof` restricts leaf proof retrieval to `CUSTOMER` (own account) and `ADMIN` (excluding `AUDITOR`).
- **Verification Guarantees:** `verifyInclusionProof` validates `level == expectedLevel`, checks `MAX_CIRCUIT_AMOUNT_MINOR` bounds, recomputes Poseidon root & sum, and cross-checks against the committed persisted `MerkleTree` (`rootHash`, `rootSumMinor`, `treeDepth`).

## 3. Scalability & Benchmarks
See [SCALABILITY_BENCHMARK.md](./SCALABILITY_BENCHMARK.md) for measured JVM + JPA `Persistable<UUID>` batching benchmarks (`16`, `100`, `1,000`, `10,000` accounts).
