# VeriLedger

Privacy-preserving financial solvency verification platform built with a double-entry financial ledger, designed for fintech platforms and Banking-as-a-Service (BaaS) providers.

## Architecture Overview

VeriLedger uses a modular monolithic Spring Boot backend and a React + TypeScript frontend:

```text
VeriLedger/
├── backend/                  # Spring Boot 3.5 (Java 21 target, Maven)
│   └── src/main/java/com/veriledger/
│       ├── config/           # Security & CORS configuration
│       ├── common/           # Shared responses, exceptions, health endpoint
│       ├── identity/         # Auth, JWT, user management (Milestone 2)
│       ├── account/          # Customer account management (Milestone 2)
│       ├── transaction/      # Deposits, withdrawals, transfers (Milestone 3)
│       └── ledger/           # Double-entry postings & reconciliation (Milestone 4)
└── frontend/                 # React + TypeScript + Vite + Axios + React Router
    └── src/
        ├── api/              # Axios client
        ├── components/       # Shared UI layout & route guards
        ├── pages/            # Application pages
        ├── routes/           # React Router configuration
        └── types/            # Shared API TypeScript interfaces
```

## Prerequisites

- **Java 21+** (configured with `--release 21` in `backend/pom.xml`)
- **Apache Maven 3.9+**
- **Node.js 20+** and **npm 10+**
- **PostgreSQL 16+** (required starting Milestone 2)

> **Windows Note:** Ensure `JAVA_HOME` points to a Java 21+ JDK and both `%JAVA_HOME%\bin` and Maven's `bin` directory are on your `PATH`.

## Environment Configuration

Copy the root template `.env.example` or `frontend/.env.example` and configure environment variables instead of hardcoding secrets:

| Variable | Description | Milestone 1 Default |
| --- | --- | --- |
| `SERVER_PORT` | Backend HTTP port | `8080` |
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/veriledger` |
| `DB_USERNAME` | PostgreSQL username | `veriledger` |
| `DB_PASSWORD` | PostgreSQL password | *(empty)* |
| `FLYWAY_ENABLED` | Enable Flyway migrations | `false` (enabled in Milestone 2) |
| `JPA_DDL_AUTO` | Hibernate schema validation mode | `none` (`validate` in Milestone 2) |
| `DB_HEALTH_ENABLED` | Include DB check in `/actuator/health` | `false` (enabled in Milestone 2) |
| `CORS_ALLOWED_ORIGINS` | Comma-separated allowed frontend origins | `http://localhost:5173` |
| `JWT_SECRET` | Signing secret for JWTs (Milestone 2+) | *(empty)* |
| `JWT_EXPIRATION_MS` | JWT validity duration in ms | `86400000` |
| `VITE_API_BASE_URL` | Backend base URL used by Axios | `http://localhost:8080` |

## Running the Project

### Backend

```bash
cd backend
mvn test
mvn spring-boot:run
```

Verify backend health endpoints:
- `GET http://localhost:8080/api/v1/health`
- `GET http://localhost:8080/actuator/health`

### Frontend

```bash
cd frontend
npm install
npm run build
npm run dev
```

Open `http://localhost:5173` in your browser.

## Milestone Progress

- [x] **Milestone 1**: Project initialization and development environment
- [x] **Milestone 2**: PostgreSQL, Flyway, identity, JWT authentication, and account management
- [x] **Milestone 3**: Financial transaction engine (deposit, withdrawal, transfer)
- [ ] **Milestone 4**: Double-entry ledger, balance derivation, and reconciliation
