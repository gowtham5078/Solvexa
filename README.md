# Solvexa (formerly VeriLedger)

Privacy-preserving financial solvency verification platform built with immutable double-entry accounting, PostgreSQL immutability triggers (`Flyway V1–V15`), Apache Kafka transactional outbox messaging, Redis caching & JWT session revocation, Ed25519 bank reserve attestations, Poseidon BN254 Merkle Sum Trees, Groth16 zero-knowledge proofs (`circom` + `snarkjs`), role-isolated React/TypeScript enterprise workspaces, and Prometheus/Grafana observability.

## Documentation Index

- Architecture Overview: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- Detailed Security & Cryptography: [docs/ARCHITECTURE_AND_SECURITY.md](docs/ARCHITECTURE_AND_SECURITY.md)
- Codebase Implementation Audit: [docs/IMPLEMENTATION_AUDIT.md](docs/IMPLEMENTATION_AUDIT.md)
- Role-Based Access Control Matrix: [docs/ROLE_ACCESS_MATRIX.md](docs/ROLE_ACCESS_MATRIX.md)
- REST API Reference: [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md)
- Verification & Testing Report: [docs/TESTING_REPORT.md](docs/TESTING_REPORT.md)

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
