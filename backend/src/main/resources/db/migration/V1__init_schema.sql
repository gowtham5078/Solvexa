-- V1: Initial core schema for VeriLedger (Identity, Account, Transaction, Double-Entry Ledger)

CREATE TABLE users (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT chk_users_role CHECK (role IN ('CUSTOMER', 'ADMIN', 'AUDITOR'))
);

CREATE INDEX idx_users_role ON users (role);

CREATE TABLE accounts (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    account_number VARCHAR(32) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_accounts_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uk_accounts_account_number UNIQUE (account_number),
    CONSTRAINT chk_accounts_currency_len CHECK (CHAR_LENGTH(currency) = 3),
    CONSTRAINT chk_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
);

CREATE INDEX idx_accounts_user_id ON accounts (user_id);

CREATE TABLE ledger_accounts (
    id UUID PRIMARY KEY,
    account_name VARCHAR(150) NOT NULL,
    account_type VARCHAR(40) NOT NULL,
    owner_account_id UUID NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_ledger_accounts_owner_account FOREIGN KEY (owner_account_id) REFERENCES accounts (id),
    CONSTRAINT uk_ledger_accounts_owner_account UNIQUE (owner_account_id),
    CONSTRAINT uk_ledger_accounts_name_currency UNIQUE (account_name, currency),
    CONSTRAINT chk_ledger_accounts_type CHECK (account_type IN ('BANK_CASH_ASSET', 'CUSTOMER_DEPOSIT_LIABILITY')),
    CONSTRAINT chk_ledger_accounts_currency_len CHECK (CHAR_LENGTH(currency) = 3),
    CONSTRAINT chk_ledger_accounts_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX idx_ledger_accounts_type_currency ON ledger_accounts (account_type, currency);

CREATE TABLE financial_transactions (
    id UUID PRIMARY KEY,
    initiated_by UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    transaction_type VARCHAR(20) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_transactions_initiated_by FOREIGN KEY (initiated_by) REFERENCES users (id),
    CONSTRAINT uk_transactions_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT chk_transactions_type CHECK (transaction_type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER')),
    CONSTRAINT chk_transactions_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT chk_transactions_currency_len CHECK (CHAR_LENGTH(currency) = 3),
    CONSTRAINT chk_transactions_status CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_transactions_initiated_by ON financial_transactions (initiated_by);
CREATE INDEX idx_transactions_created_at ON financial_transactions (created_at);

CREATE TABLE ledger_entries (
    id UUID PRIMARY KEY,
    transaction_id UUID NOT NULL,
    ledger_account_id UUID NOT NULL,
    entry_side VARCHAR(10) NOT NULL,
    amount_minor BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_ledger_entries_transaction FOREIGN KEY (transaction_id) REFERENCES financial_transactions (id),
    CONSTRAINT fk_ledger_entries_ledger_account FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT chk_ledger_entries_side CHECK (entry_side IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_ledger_entries_amount_positive CHECK (amount_minor > 0)
);

CREATE INDEX idx_ledger_entries_transaction_id ON ledger_entries (transaction_id);
CREATE INDEX idx_ledger_entries_ledger_account_id ON ledger_entries (ledger_account_id);
CREATE INDEX idx_ledger_entries_account_created ON ledger_entries (ledger_account_id, created_at);
