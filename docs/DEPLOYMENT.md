# Solvexa Deployment Guide

## 1. Spring Profiles & Environment Separation
- `default` / `dev`: Reads `.env` / environment variables; supports local Compose (`postgres`, `redis`, `kafka`, `bank-simulator`, `backend`, `frontend`, `prometheus`, `grafana`).
- `staging` (`SPRING_PROFILES_ACTIVE=staging`): Disables open-in-view, hides error stack traces (`include-stacktrace: never`), enforces Hikari bounds (`max-pool-size: 20`), requires Kafka/Redis/Rate-Limit active.
- `prod` (`SPRING_PROFILES_ACTIVE=prod`): Activates K8s/ECS actuator health probes, Hikari `max-pool-size: 30`, JDBC batch size `500`, and `ANCHORING_MODE=s3-object-lock` readiness.
- `test` (`application-test.yml`): H2 in `MODE=PostgreSQL` with Flyway `V1`–`V17`, Redis disabled by default unless overridden (`Milestone13Phase*`).

## 2. Container Security Hardening
All service Dockerfiles enforce non-root execution and container health probes:
- `backend/Dockerfile`: Unprivileged `solvexa` user, bundled Node 22 + `zk-engine` artifacts, `HEALTHCHECK` on `/actuator/health`.
- `frontend/Dockerfile`: Unprivileged `nginxinc/nginx-unprivileged:1.27-alpine` on port `8080`, security headers (`X-Frame-Options: DENY`, CSP), `HEALTHCHECK`.
- `bank-simulator/Dockerfile`: Built-in unprivileged `USER node`, `HEALTHCHECK` on `/health`.

## 3. CI/CD Pipeline (`.github/workflows/ci.yml`)
Stages run sequentially/gated on `main`/`master` pushes and PRs:
1. `zk-and-bank-tests`: Bank simulator Ed25519 suite + Circom/snarkjs Groth16 suite.
2. `backend-build-and-test`: Password-authenticated Redis 7 container + ZK engine deps + full `mvn -B test`.
3. `frontend-test-and-build`: `npx tsc --noEmit`, `npm audit --omit=dev --audit-level=high` (fail-closed), Vitest suite, and Vite production bundle.
4. `terraform-and-compose-validate`: `terraform init -backend=false && terraform validate`, `docker compose config -q`, and image builds.
