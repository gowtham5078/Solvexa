# Solvexa Verification & Test Execution Report

## 1. Latest Verified Execution Matrix
| Component | Command | Observed Result | Scope & Environment |
|---|---|---|---|
| **Backend (`veriledger-backend`)** | `mvn test` | **46 passed, 0 failed, 0 skipped** (`BUILD SUCCESS`) | Full unit + integration suite (H2 `MODE=PostgreSQL` + Flyway `V1`–`V17`, Redis 7.4.11 auth on `localhost:6379`, real Node/snarkjs Groth16 `zk-engine`, Ed25519 signature tests, concurrent withdrawal race, `mustChangePassword` gate, `AUDITOR` RBAC & privacy isolation, reversal `TransactionTemplate` idempotency) |
| **Frontend (`veriledger-frontend`)** | `npx tsc --noEmit && npm test -- --run && npm run build` | **0 TS errors · 11 passed (2 files) · Production Vite bundle built** | Component, RBAC routing, currency math, `ConfirmDialog` state reset, `DataTable` sorting, and mocked API integration tests via Vitest |
| **Frontend Prod Audit** | `npm audit --omit=dev --audit-level=high` | **0 high/critical vulnerabilities** | Production runtime dependency tree (`vite` / React / Axios) |
| **ZK Engine (`veriledger-zk-engine`)** | `npm test` | **3 passed, 0 failed, 0 skipped** | Real `snarkjs` Groth16 proving & verifying (`SOLVENCY_MST_D4_V1`: solvent, non-solvent `solvent=0`, tampered public input & witness rejection) |
| **Bank Simulator** | `npm test` | **1 passed, 0 failed, 0 skipped** | Ed25519 SPKI key generation & canonical attestation payload signing |
| **Docker Compose Config** | `docker compose config -q` | **Exit code 0** | Validated full multi-container topology, internal network separation, non-root service configs & healthchecks |

## 2. Key New Production-Hardening Scenarios Verified (`ProductionHardeningVerificationIntegrationTest`)
1. **Password Complexity & Rotation Gate:** Weak password registration rejected `400`; `must_change_password=true` accounts receive `403 Forbidden` on operational APIs while allowed `/auth/me` & `/auth/change-password`; password change immediately bumps `token_version` invalidating older tokens.
2. **Logout Token Invalidation:** `POST /api/v1/auth/logout` bumps `token_version`, revokes JTI in Redis, and persists `USER_LOGOUT` in the SHA-256 audit hash chain.
3. **Read-Only Auditor Isolation (`Milestone6/7/8/9/10/12`, `Overhaul`, `Section16`):** Confirmed `AUDITOR` receives `403 Forbidden` on `eligible-for-proof`, Merkle builds, anchor writes, attestation submissions/revocations, proof generation, and ledger entry exploration, while `SnapshotResponse.balances` is stripped for assigned auditors.
4. **Concurrent Overdraft Prevention:** 5 concurrent `5,000`-minor withdrawals against a `10,000`-minor balance never leave negative balances and preserve global `debits == credits`.
5. **Transaction Reversal Idempotency:** Exact key replay returns `200 OK` (`idempotentReplay=true`); retrying same `Idempotency-Key` with mismatched `correctedAmountMinor` cleanly returns `409 Conflict`.
