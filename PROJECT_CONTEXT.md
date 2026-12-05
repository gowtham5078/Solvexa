
# VeriLedger – Project Context

## 1. Project Overview

VeriLedger is a privacy-preserving financial solvency verification platform designed for fintech platforms and Banking-as-a-Service (BaaS) providers.

These platforms maintain customer balances in internal financial ledgers while the corresponding funds are held collectively in pooled bank accounts.

The main problem is determining whether the platform has sufficient available financial assets to cover all customer liabilities without exposing individual customer balances.

VeriLedger aims to solve this through:

- Double-entry financial accounting.
- Event-driven transaction processing.
- Merkle Sum Trees.
- Digitally signed bank asset attestations.
- Zero-knowledge proofs.
- Independent proof verification.

## 2. Core Mathematical Objective

Let:

- B_i = Individual customer balance.
- N = Total number of customers.
- L = Total customer liabilities.
- A = Authenticated available bank assets.

The system must establish:

L = Sum(B_i), for all customers i

And verify:

A >= L

The system must eventually prove this condition without revealing individual customer balances.

## 3. Technology Stack

Frontend:
- React
- TypeScript
- Vite
- Axios
- React Router

Backend:
- Java 21
- Spring Boot
- Spring Web
- Spring Data JPA
- Spring Security
- JWT
- Maven

Database:
- PostgreSQL
- Flyway database migrations

Future event processing:
- Apache Kafka
- Transactional Outbox Pattern

Future cryptography:
- Poseidon Hash
- Merkle Sum Tree
- Circom
- snarkjs
- Node.js

Testing:
- JUnit 5
- Mockito
- Testcontainers

Deployment:
- Docker
- Docker Compose

## 4. Architecture

The application will initially use a modular monolithic Spring Boot backend.

Backend modules:

1. Identity Module
2. Account Module
3. Transaction Module
4. Ledger Module
5. Reconciliation Module
6. Snapshot Module
7. Merkle Module
8. Bank Attestation Module
9. Proof Module
10. Verification Module
11. Audit Module

The initial implementation will only develop the first four milestones.

The remaining modules will be implemented later.

## 5. Financial Accounting Rules

The financial ledger is the source of truth.

All monetary values must be stored as integer minor units (paise for INR), using Java long and PostgreSQL BIGINT.

Never use float or double for monetary calculations.

Every posted financial transaction must have balanced debit and credit entries.

Total debits must equal total credits for each journal transaction.

Customer account balances must be derived from ledger entries. A cached balance may be maintained as a projection, but it must not replace the ledger as the source of truth.

### Deposit Example

Customer deposits ₹5,000.

Debit:
- Bank Cash Asset: 500000 paise

Credit:
- Customer Deposit Liability: 500000 paise

### Withdrawal Example

Customer withdraws ₹2,000.

Debit:
- Customer Deposit Liability: 200000 paise

Credit:
- Bank Cash Asset: 200000 paise

### Transfer Example

Customer A transfers ₹1,000 to Customer B.

Debit:
- Customer A Deposit Liability: 100000 paise

Credit:
- Customer B Deposit Liability: 100000 paise

A transfer must not change the total customer liabilities.

## 6. User Roles

CUSTOMER:
- Register and log in.
- Create an account.
- View their own balance.
- Deposit and withdraw funds.
- Transfer funds.
- View their own transaction history.

ADMIN:
- View customer accounts.
- View transactions.
- View system-level ledger information.
- Monitor financial operations.

AUDITOR:
- Reserved for future read-only access to financial snapshots and verification reports.

## 7. Important Engineering Requirements

- Use clean architecture and modular packages.
- Follow REST API conventions.
- Use DTOs instead of exposing JPA entities directly.
- Use Bean Validation for request validation.
- Use BCrypt for password hashing.
- Use JWT authentication and role-based authorization.
- Use database transactions for financial operations.
- Use idempotency keys for transaction requests.
- Prevent duplicate financial postings.
- Prevent concurrent withdrawals from creating negative balances.
- Keep posted ledger entries immutable.
- Use database constraints wherever appropriate.
- Add proper exception handling and meaningful API responses.
- Write unit and integration tests.
- Never hardcode secrets.
- Use environment variables for configuration.
- Maintain readable documentation.

## 8. Current Development Scope

The first four milestones are:

Milestone 1:
Project initialization and development environment.

Milestone 2:
PostgreSQL database, user management, authentication and account management.

Milestone 3:
Deposits, withdrawals, transfers and transaction APIs.

Milestone 4:
Double-entry ledger, balance calculation, accounting validation and reconciliation tests.

Do not implement Kafka, Merkle Trees, bank attestations or zero-knowledge proofs in this initial development stage.

## 9. Development Philosophy

Implement the application incrementally.

Do not generate the entire application in one step.

For every milestone:& "C:\Program Files\Apache\apache-maven-3.9.11\bin\mvn.cmd" -version

1. Inspect the existing code.
2. Create an implementation plan.
3. Explain the proposed architecture.
4. Implement the required functionality.
5. Run the application.
6. Execute automated tests.
7. Fix all discovered errors.
8. Document the completed work.
9. Report files created or modified.
10. Wait for approval before moving to the next milestone.

Never claim a feature works unless it has been tested.
