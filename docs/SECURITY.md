# Solvexa Security Architecture

## 1. Authentication & Session Governance
- **Password Hashing:** BCrypt (`BCryptPasswordEncoder`) with a 72-byte UTF-8 ceiling (`AuthServiceImpl.validatePasswordBytes`) and complexity enforcement (minimum 8 characters, uppercase, lowercase, digit, special character).
- **Brute-Force Lockout:** Pessimistic row lock (`findByEmailIgnoreCaseForUpdate`) tracks failed logins in `users.failed_login_attempts`; 5 consecutive failures set `users.locked_until = now + 900s` (15 minutes) and emit `LOGIN_TEMP_LOCKED`.
- **Stateless JWT & Immediate Revocation:**
  - `JwtService` signs HS256 JWTs (`id`, `sub`, `email`, `role`, `tv` = `token_version`).
  - `TokenRevocationService` revokes individual `jti` claims in Redis (`jti` TTL = remaining token lifetime).
  - `AuthServiceImpl.logout` and `changePassword` increment `users.token_version`, immediately invalidating all previously issued tokens across instances (`JwtAuthenticationFilter` rejects `up.getTokenVersion() != tokenVersion`) and recording `USER_LOGOUT` / `USER_PASSWORD_CHANGED` in the immutable audit hash chain.
- **Forced Credential Rotation:** Accounts flagged `must_change_password = true` are blocked with HTTP `403 Forbidden` by `JwtAuthenticationFilter` for all endpoints except `POST /api/v1/auth/change-password`, `POST /api/v1/auth/logout`, `GET /api/v1/auth/me`, and `/api/v1/health`, `/actuator/health`.

## 2. Server-Side Authorization (RBAC & Privacy)
- **Role Enforcement (`SecurityConfig` + `@PreAuthorize`):**
  - `CUSTOMER`: Self-service account creation (`POST /api/v1/accounts`), self-owned deposits/withdrawals/transfers, own statements, and own Merkle inclusion proofs. Public `/api/v1/auth/register` unconditionally assigns `Role.CUSTOMER`.
  - `ADMIN`: Staff invitation/role management, user lock/unlock, snapshot generation, Merkle tree build, external anchoring, bank key lifecycle management, bank attestation submission/revocation, ZK proof generation, ledger exploration, reversals, system health, and `/actuator/prometheus`.
  - `AUDITOR`: Strictly **read-only** regarding financial mutations and cryptographic infrastructure (`403 Forbidden` on Merkle build, anchor creation, attestation submission/revocation, proof generation, and ledger entry exploration). Permitted to review **only assigned snapshots** (`AuditorAssignment`), attach audit evidence, approve/reject snapshots, and independently verify proofs (`verifyProofById` / `verifySubmittedProof`).
- **Auditor Privacy Preservation:** Individual `SnapshotResponse.balances` lists are stripped (`List.of()`) for `Role.AUDITOR` (`SnapshotServiceImpl`, `AuditorWorkflowServiceImpl`), and `MerkleTreeStructureResponse` redacts Level-0 leaf balances while preserving aggregate sums.

## 3. Edge & API Protections
- **Rate Limiting (`ApiRateLimitFilter` + `RedisRateLimiterService`):** Atomic Lua `INCR`/`EXPIRE` fixed-window counters in Redis with bounded (`MAX_LOCAL_BUCKETS = 10,000`) JVM `ConcurrentHashMap` fallback if Redis is disabled or unreachable:
  - `/api/v1/auth/login` (5/min/IP)
  - `/api/v1/auth/register` (5/hr/IP)
  - `/api/v1/auth/activate` (10/hr/IP)
  - `/api/v1/auth/change-password` (10/hr/user)
  - `/api/v1/transactions/{deposit,withdraw,transfer}` (120/min/user)
  - `/api/v1/proofs/snapshots/*/generate*` (3/10min/user)
  - `/api/v1/proofs/**/verify*` (30/min/IP)
- **Trusted Proxy IP Resolution:** `ApiRateLimitFilter.resolveClientIp` parses `X-Forwarded-For` right-to-left skipping configured trusted proxies (`app.rate-limit.trusted-proxies`) to prevent client IP spoofing.
- **Security Headers & CORS:** CSP (`default-src 'self'`), strict referrer policy, nginx header hardening (`X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`), and CORS allowlisting `Authorization`, `Content-Type`, `Idempotency-Key`, `X-Request-Id`.
- **Secrets Separation:** Credentials injected strictly via environment variables; non-root `USER` enforced across `backend`, `frontend`, and `bank-simulator` containers.
