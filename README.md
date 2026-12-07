# VeriLedger

Privacy-preserving financial solvency verification platform built with double-entry accounting, PostgreSQL immutability controls, Apache Kafka outbox messaging, Ed25519 bank attestations, Poseidon BN254 Merkle Sum Trees, Groth16 zero-knowledge proofs (`circom` + `snarkjs`), React/TypeScript portals, and Prometheus/Grafana monitoring.

Detailed cryptographic, schema, API, and threat-model documentation lives in [docs/ARCHITECTURE_AND_SECURITY.md](docs/ARCHITECTURE_AND_SECURITY.md).

## Architecture Overview

```text
VeriLedger/
├── backend/                  # Spring Boot 3.5 (Java 21, Maven, Flyway V1–V14, Actuator/Prometheus)
├── bank-simulator/           # Standalone Ed25519 custody bank simulator (Node.js)
├── zk-engine/                # Circom 2.2.3 circuit (solvency.circom) + snarkjs Groth16 prover/verifier
├── frontend/                 # React 19 + TypeScript + Vite portals (Customer, Admin, Auditor, Verifier)
├── monitoring/               # Prometheus scrape config & Grafana provisioning/dashboard
├── docs/                     # Architecture, cryptography, and API specification
└── docker-compose.yml        # Full-stack deployment (Postgres, Kafka, Backend, Frontend, Bank, Prometheus, Grafana)
```

## Prerequisites

- **Local Development:** Java 21+, Maven 3.9+, Node.js 20+, PostgreSQL 16+, Apache Kafka 3.9+, Redis 7.x, `circom` 2.2+ (or Docker Engine for full Compose stack)
- **Containerized Deployment:** Docker & Docker Compose v2

## Quick Start

### Option A — Full Docker Compose Stack (Step 12.5 & 12.6)

```bash
docker compose up --build
```

Exposed services:
- Frontend UI: `http://localhost:5173`
- Backend API & Prometheus Metrics: `http://localhost:8080/api/v1/health`, `http://localhost:8080/actuator/prometheus`
- Bank Simulator: `http://localhost:8090/health`
- Kafka UI: `http://localhost:8085`
- Prometheus: `http://localhost:9090`
- Grafana Dashboard (`admin` / `admin`): `http://localhost:3000`

### Option B — Local Services

1. **ZK Engine:**
   ```bash
   cd zk-engine
   npm install
   npm run compile
   npm test
   ```
2. **Bank Simulator:**
   ```bash
   cd bank-simulator
   npm test
   node src/server.mjs
   ```
3. **Backend:**
   ```bash
   cd backend
   mvn test
   mvn spring-boot:run
   ```
4. **Frontend:**
   ```bash
   cd frontend
   npm install
   npm test
   npm run build
   npm run dev
   ```

## Milestone Progress (1–13 Complete)

- [x] **Milestone 1**: Project initialization and development environment
- [x] **Milestone 2**: PostgreSQL, Flyway, identity, JWT authentication, and account management
- [x] **Milestone 3**: Financial transaction engine (deposit, withdrawal, transfer)
- [x] **Milestone 4**: Double-entry ledger, balance derivation, immutability controls, hash-chained audit logs, and reconciliation
- [x] **Milestone 5**: Kafka, transactional outbox, and idempotent consumers with retry & dead-letter handling
- [x] **Milestone 6**: Reconciliation, ledger-watermark snapshots, immutability controls, and population completeness checks
- [x] **Milestone 7**: Independent auditor workflow, completeness evidence, and external WORM anchoring
- [x] **Milestone 8**: Bank simulator and Ed25519 bank asset attestation verification
- [x] **Milestone 9**: Poseidon BN254 Merkle Sum Tree, inclusion proofs, and external anchor comparison
- [x] **Milestone 10**: Zero-knowledge Groth16 solvency proof engine (`zk-engine` Circom + snarkjs) and circuit/vkey versioning
- [x] **Milestone 11**: Role-based React/TypeScript dashboards (Customer, Admin, Auditor, Independent Verifier), security hardening, and testing
- [x] **Milestone 12**: End-to-end accounting/solvency/anti-tampering test matrix, Docker Compose stack, Prometheus/Grafana monitoring, and documentation
- [x] **Milestone 13**: Redis integration, dashboard summary caching with post-commit invalidation, atomic Lua API rate limiting, and async ZK proof job status tracking (`proof:job:{jobId}`)
