# Solvexa (formerly VeriLedger)

Privacy-preserving financial solvency verification platform built with immutable double-entry accounting, PostgreSQL immutability triggers (`Flyway V1–V18`), Apache Kafka transactional outbox messaging with worker claim leases, Redis caching & JWT `token_version` revocation, Ed25519 bank reserve attestations, Poseidon BN254 Merkle Sum Trees, Groth16 zero-knowledge proofs (`circom` + `snarkjs`), role-isolated React/TypeScript enterprise workspaces, Terraform AWS IaC, and Prometheus/Grafana observability.

## Documentation Index

- Architecture Overview: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- Security Architecture & Controls: [docs/SECURITY.md](docs/SECURITY.md)
- Threat Model & Trust Boundaries: [docs/THREAT_MODEL.md](docs/THREAT_MODEL.md)
- Database Architecture (`V1–V18`): [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md)
- Financial Integrity & Double-Entry: [docs/FINANCIAL_INTEGRITY.md](docs/FINANCIAL_INTEGRITY.md)
- Merkle Sum Tree Architecture & Benchmarks: [docs/MERKLE_SUM_TREE.md](docs/MERKLE_SUM_TREE.md) · [docs/SCALABILITY_BENCHMARK.md](docs/SCALABILITY_BENCHMARK.md)
- Zero-Knowledge Proof Architecture & Scaling: [docs/ZK_PROOF_ARCHITECTURE.md](docs/ZK_PROOF_ARCHITECTURE.md) · [docs/ZK_SCALABILITY_REPORT.md](docs/ZK_SCALABILITY_REPORT.md)
- Bank Attestation & Key Lifecycle: [docs/BANK_ATTESTATION.md](docs/BANK_ATTESTATION.md)
- Role-Based Access Control Matrix: [docs/ROLE_ACCESS_MATRIX.md](docs/ROLE_ACCESS_MATRIX.md)
- REST API Reference: [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md)
- Deployment, Infrastructure & Monitoring: [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) · [docs/INFRASTRUCTURE.md](docs/INFRASTRUCTURE.md) · [docs/MONITORING.md](docs/MONITORING.md)
- Backup, Recovery & Incident Response: [docs/BACKUP_AND_RECOVERY.md](docs/BACKUP_AND_RECOVERY.md) · [docs/INCIDENT_RESPONSE.md](docs/INCIDENT_RESPONSE.md)
- Verification & Production Readiness: [docs/TESTING.md](docs/TESTING.md) · [docs/PRODUCTION_READINESS.md](docs/PRODUCTION_READINESS.md)

## Repository Layout

```text
Solvexa/
├── backend/                  # Spring Boot 3.5 (Java 21, Maven, Flyway V1–V15, Redis, Kafka, Prometheus)
├── bank-simulator/           # Standalone Ed25519 custody bank reserve simulator (Node.js)
├── zk-engine/                # Circom 2.2.3 circuit (solvency.circom) + snarkjs Groth16 prover/verifier
├── frontend/                 # React 19 + TypeScript + Vite portals (Customer, Admin, Auditor, Verifier)
├── monitoring/               # Prometheus scrape config & Grafana provisioning/dashboard
├── docs/                     # Architecture, Audit, RBAC Matrix, API Docs, and Testing Report
└── docker-compose.yml        # Full-stack deployment (Postgres, Redis, Kafka, Backend, Frontend, Bank, Prometheus, Grafana)
```

## Prerequisites

- **Local Development:** Java 21+, Maven 3.9+, Node.js 20+, PostgreSQL 16+, Apache Kafka 3.9+, Redis 7.x, `circom` 2.2+
- **Containerized Deployment:** Docker & Docker Compose v2

## Quick Start

### Option A — Full Docker Compose Stack

```bash
docker compose up --build
```

### Option B — Local Services

1. **ZK Engine:**
   ```bash
   cd zk-engine && npm install && npm run compile && npm test
   ```
2. **Bank Simulator:**
   ```bash
   cd bank-simulator && npm test && node src/server.mjs
   ```
3. **Backend (`ADMIN_BOOTSTRAP_*` optional env vars for first-boot operator seeding):**
   ```bash
   cd backend && mvn test && mvn spring-boot:run
   ```
4. **Frontend:**
   ```bash
   cd frontend && npm install && npm test && npm run build && npm run dev
   ```

Exposed services:
- Frontend UI: `http://localhost:5173`
- Backend API & Prometheus Metrics: `http://localhost:8080/api/v1/health`, `http://localhost:8080/actuator/prometheus`
- Bank Simulator: `http://localhost:8090/health`
- Kafka UI: `http://localhost:8085`
- Prometheus: `http://localhost:9090`
- Grafana: `http://localhost:3000`
