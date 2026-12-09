# Solvexa Role-Based Access Control (RBAC) Matrix

## 1. Defined Roles & Intended Scope

| Role | Onboarding Path | Scope & Separation of Duties |
|---|---|---|
| **CUSTOMER** | Public self-registration (`/register`) or admin user management | Owns personal custody accounts, executes deposits/withdrawals/transfers, downloads account statements, manages own password, and verifies personal Merkle inclusion & published solvency proofs. Zero access to other users, admin ledger controls, or internal snapshot management. |
| **ADMIN** | Initial bootstrap (`ADMIN_BOOTSTRAP_*`) or provisioned by an existing Admin (`/api/v1/admin/users/provision`) | Platform operator: user & staff lifecycle, account freeze/unfreeze/close, double-entry ledger inspection & compensating reversals, snapshot creation, auditor assignment, Merkle/ZK orchestration, bank key management, audit checkpoints, and system health monitoring. |
| **AUDITOR** | Provisioned strictly by an existing Admin via invitation token or temporary password | Independent read-only assurance reviewer: accesses assigned snapshots, population completeness metrics, redacted Merkle Sum Tree nodes, Ed25519 bank attestations, audit hash-chain verification, evidence attachment, and completeness sign-off decisions (`APPROVED` / `REJECTED`). Cannot initiate customer financial transactions, modify balances, or provision users. |

---

## 2. Backend Route & Endpoint Permission Matrix

Enforced at two defense-in-depth layers: HTTP `SecurityConfig` filter chain rules and controller `@PreAuthorize` annotations, plus per-resource ownership/assignment checks inside service implementations.

| Endpoint Prefix / Path | Anonymous | CUSTOMER | AUDITOR | ADMIN | Resource Ownership / Isolation |
|---|---|---|---|---|---|
| `GET /api/v1/health`, `/actuator/health`, `/actuator/prometheus` | Permit | Permit | Permit | Permit | Public operational probes |
| `POST /api/v1/auth/register`, `/login`, `/activate` | Permit | Permit | Permit | Permit | `/register` forces `CUSTOMER`; `/activate` validates SHA-256 token |
| `GET /api/v1/auth/me`, `POST /logout`, `POST /change-password` | Deny (401) | Allow | Allow | Allow | Strictly scoped to authenticated principal |
| `POST/GET /api/v1/accounts/**` | Deny | Allow | Deny (403) | Allow | Customers limited to owned accounts only (`enforceAccountAccess`) |
| `POST/GET /api/v1/transactions/**` | Deny | Allow | Deny (403) | Allow | Customers limited to owned accounts (`enforceAccountAccess`) |
| `GET /api/v1/ledger/accounts/{id}/balance`, `.../transactions/{id}/entries` | Deny | Allow | Allow | Allow | Service validates caller owns resource (Customer), is Auditor, or is Admin |
| `GET /api/v1/proofs/published`, `/proofs/{id}`, `/circuits`, `/jobs/{id}/status` | Deny | Allow | Allow | Allow | Public verification artifacts for authenticated stakeholders |
| `POST /api/v1/proofs/{id}/verify`, `/verify-independent` | Deny | Allow | Allow | Allow | Independent cryptographic verification |
| `POST /api/v1/proofs/snapshots/{id}/generate`, `/generate-async` | Deny | Deny (403) | Allow | Allow | Proof generation requires Admin or assigned Auditor |
| `GET /api/v1/proofs/{id}/verifications` | Deny | Deny (403) | Allow | Allow | Audit trail of proof verification runs |
| `POST/GET /api/v1/merkle/snapshots/{id}/build`, `/compare-anchor` | Deny | Deny (403) | Allow | Allow | Assurance operation |
| `GET /api/v1/merkle/snapshots/{id}/nodes` | Deny | Deny (403) | Allow | Allow | **Auditor sees Level 0 `nodeSumMinor = null` (`sumRedacted: true`)** |
| `GET /api/v1/merkle/snapshots/{id}/accounts/{accId}/proof` | Deny | Allow | Allow | Allow | Customers verified to own `accountId` |
| `POST /api/v1/snapshots/generate` | Deny | Deny (403) | Deny (403) | Allow | Admin-only snapshot initiation |
| `GET /api/v1/snapshots/**` | Deny | Deny (403) | Allow | Allow | **Auditor view excludes individual customer `balances`** |
| `GET/POST /api/v1/auditor/auditors`, `/assignments` | Deny | Deny (403) | Deny (403) | Allow | Admin assigns independent auditors |
| `GET /api/v1/auditor/assignments/me`, `POST .../review` | Deny | Deny (403) | Allow | Deny (403) | Auditor review isolation enforced by assigned `auditorId` |
| `GET/POST /api/v1/auditor/snapshots/{id}/reconciliation`, `/evidence`, `/eligible-for-proof` | Deny | Deny (403) | Allow | Allow | Auditors restricted strictly to their assigned snapshots |
| `/api/v1/anchors/**`, `/api/v1/audit/**` | Deny | Deny (403) | Allow | Allow | Assurance & audit log endpoints |
| `POST /api/v1/attestations/keys`, `.../revoke` | Deny | Deny (403) | Deny (403) | Allow | Key governance restricted to Admins |
| `GET /api/v1/attestations/**`, `POST /api/v1/attestations/**` | Deny | Deny (403) | Allow | Allow | Custodian reserve attestation submission & inspection |
| `/api/v1/admin/**` (Users, Accounts, Ledger, Reversals, Transactions, Analytics, Health) | Deny | Deny (403) | Deny (403) | Allow | Strictly isolated to `ADMIN` role |

---

## 3. Frontend Route Protection

All authenticated application routes are wrapped in `<ProtectedRoute allowedRoles={...} />`:
- Unauthenticated users visiting protected paths redirect to `/login`.
- Authenticated users whose role is not in `allowedRoles` are redirected to their designated workspace (`/dashboard`, `/admin`, or `/auditor`), or `/forbidden`.
- Public routes: `/`, `/login`, `/register`, `/activate`, `/verify`, `/forbidden`.
