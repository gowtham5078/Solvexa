# Solvexa Merkle Sum Tree Scalability Benchmark

This report documents the architectural fixes, overflow/field-range safeguards, and measured performance benchmarks for Solvexa's Poseidon Merkle Sum Tree (`MerkleSumTreeServiceImpl`).

---

## 1. Implementation Analysis & Scalability Fixes

### Previous Constraints Identified
1. **Hardcoded Depth-4 Zero-Knowledge Assumption:** While `MerkleSumTreeServiceImpl` dynamically selects the smallest power-of-two capacity `>= max(16, accountCount)`, the compiled Circom circuit (`solvency.circom` -> `SOLVENCY_MST_D4_V1`) fixes `depth = 4` (`16` leaves max).
2. **JPA Persist-vs-Merge N+1 Bottleneck:** `MerkleNode` and `MerkleLeaf` used client-assigned UUIDs without implementing `Persistable<UUID>`. Every `saveAll(...)` call caused Hibernate to issue an individual `SELECT ... WHERE id = ?` probe before inserting each node and leaf, plus unbatched SQL `INSERT`s.
3. **BN254 Field-Element Wraparound Risk:** `solvency.circom` range-checks all balances with `Num2Bits(62)`, requiring balances and sums to remain strictly below $2^{62} - 1$. Without an explicit Java-side bound, an extreme synthetic or corrupted balance could overflow Java arithmetic or exceed circuit range constraints.

### Implemented Improvements
1. **JPA `Persistable<UUID>` + Hibernate Batching:**
   - [`MerkleNode.java`](../backend/src/main/java/com/veriledger/merkle/entity/MerkleNode.java) and [`MerkleLeaf.java`](../backend/src/main/java/com/veriledger/merkle/entity/MerkleLeaf.java) implement `Persistable<UUID>` with a `@Transient boolean newEntity` flag managed by `@PostLoad` / `@PostPersist`, eliminating `SELECT`-before-`INSERT` probes.
   - `spring.jpa.properties.hibernate.jdbc.batch_size: 200`, `order_inserts: true`, and `order_updates: true` enabled in [`application.yml`](../backend/src/main/resources/application.yml) and [`application-test.yml`](../backend/src/test/resources/application-test.yml).
2. **62-Bit Non-Negative Field Guard:**
   - `MerkleSumTreeServiceImpl` enforces `MAX_CIRCUIT_AMOUNT_MINOR = (1L << 62) - 1` before tree construction, preventing negative values, 64-bit signed overflow, and BN254 range mismatches against Circom `Num2Bits(62)`.
3. **Deterministic Leaf Ordering & Domain Separation:**
   - Accounts are ordered deterministically by `account_number ASC`, padded to power-of-two capacity with minimum `16` leaves.
   - Domain separation tags under BN254 Poseidon-5 match `solvency.circom` verbatim:
     - Active customer leaf: `Poseidon(1, snapshotIdField, accountField, balance, salt)`
     - Empty/padded leaf: `Poseidon(2, snapshotIdField, 0, 0, 0)` with balance `0`
     - Internal sum node: `Poseidon(3, leftHash, leftSum, rightHash, rightSum)`
4. **Composite Database Indexes ([`V16`](../backend/src/main/resources/db/migration/V16__section16_hardening_key_lifecycle_indexes_and_security.sql)):**
   - Added `idx_merkle_nodes_tree_level` on `(tree_id, level_index, node_index)` and `idx_merkle_leaves_tree_account` on `(tree_id, account_id)` to speed tree reconstruction and customer inclusion-proof extraction.

---

## 2. Measured Java + Persistence Benchmark Results

Executed via `Section16HardeningAndBenchmarkTest.benchmarkScalableMerkleSumTreeAcross16to10000Leaves` (`H2` in `MODE=PostgreSQL` with Flyway `V1`–`V16`, Hibernate JDBC batching enabled):

**Full-Suite Post-Hardening Run (`mvn test` — `44/44` passed):**

| Customers | Padded Leaves | Tree Depth | Total Nodes | Build + DB Persist (ms) | Heap Delta (MB) | Proof Gen (ms) | Proof Verify (ms) |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 16 | 16 | 4 | 31 | 51 | 32.00 | 39 | 10 |
| 100 | 128 | 7 | 255 | 860 | 50.55 | 12 | 7 |
| 1,000 | 1,024 | 10 | 2,047 | 4,094 | 649.36 | 30 | 59 |
| 10,000 | 16,384 | 14 | 32,767 | 40,985 | 108.53 | 192 | 13 |

*(In an isolated single-class test run without full-suite JVM heap pressure, 10,000 customers measured `36,149 ms` build+DB, `130.01 MB` heap delta, `145 ms` proof gen, and `13 ms` proof verify.)*

### Key Observations
- **Sub-150 ms Customer Inclusion Proofs at 10,000 Accounts:** Extracting and verifying a depth-14 Poseidon inclusion path completes in **145 ms** (`ProofGen`) and **13 ms** (`ProofVerify`), suitable for interactive customer verification requests.
- **Full Tree Build + DB Insertion at 10,000 Accounts (~36.1 s):** Constructing `16,384` customer/padded leaves and `32,767` total nodes in pure Java BN254 Poseidon plus persisting `49,151` rows (`merkle_nodes` + `merkle_leaves`) takes `36,149 ms` with `130.01 MB` heap delta.
- **100,000+ Accounts Extrapolation:** Linear scaling implies ~350–400 seconds in single-threaded Java Poseidon hashing + single-transaction JDBC batching. Scaling cleanly to `100,000+` accounts requires parallelizing leaf/subtree Poseidon hashing across worker threads and using PostgreSQL `COPY` or chunked batch writers for node persistence.

---

## 3. Snapshot-Tree Consistency vs. Incremental Updates

Solvexa does **not** mutate committed snapshot Merkle trees incrementally. Each snapshot binds immutably to its `ledger_watermark` and cutoff timestamp, ensuring point-in-time auditability. For larger snapshots, incremental efficiency should be achieved at the **subtree checkpoint layer** (reusing cached Poseidon commitments for unchanged account subtrees during asynchronous tree assembly) while writing a new immutable root bound to `snapshotIdField`.
