-- V6: Milestone 6 - Monotonic ledger sequence watermark, financial_snapshots, and snapshot_balances

CREATE SEQUENCE ledger_entry_seq START WITH 1 INCREMENT BY 1;

ALTER TABLE ledger_entries
    ADD COLUMN ledger_sequence BIGINT NOT NULL DEFAULT NEXTVAL('ledger_entry_seq');

ALTER TABLE ledger_entries
    ADD CONSTRAINT uk_ledger_entries_sequence UNIQUE (ledger_sequence);

CREATE INDEX idx_ledger_entries_sequence ON ledger_entries (ledger_sequence);

CREATE TABLE financial_snapshots (
    id UUID PRIMARY KEY,
    currency VARCHAR(3) NOT NULL,
    cutoff_time TIMESTAMP WITH TIME ZONE NOT NULL,
    ledger_watermark BIGINT NOT NULL,
    account_count INTEGER NOT NULL,
    total_liabilities_minor BIGINT NOT NULL,
    total_bank_assets_minor BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    reconciliation_passed BOOLEAN NOT NULL,
    supersedes_snapshot_id UUID NULL,
    creation_reason VARCHAR(255) NOT NULL,
    population_evidence TEXT NOT NULL,
    created_by UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_snapshots_supersedes FOREIGN KEY (supersedes_snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_snapshots_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT chk_snapshots_currency_len CHECK (CHAR_LENGTH(currency) = 3),
    CONSTRAINT chk_snapshots_watermark_non_neg CHECK (ledger_watermark >= 0),
    CONSTRAINT chk_snapshots_account_count_non_neg CHECK (account_count >= 0),
    CONSTRAINT chk_snapshots_liabilities_non_neg CHECK (total_liabilities_minor >= 0),
    CONSTRAINT chk_snapshots_status CHECK (status IN ('CREATED', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_snapshots_currency_created ON financial_snapshots (currency, created_at DESC);
CREATE INDEX idx_snapshots_status ON financial_snapshots (status);

CREATE TABLE snapshot_balances (
    id UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL,
    account_id UUID NOT NULL,
    ledger_account_id UUID NOT NULL,
    account_number VARCHAR(32) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    total_credits_minor BIGINT NOT NULL,
    total_debits_minor BIGINT NOT NULL,
    balance_minor BIGINT NOT NULL,
    CONSTRAINT fk_snapshot_balances_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_snapshot_balances_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT fk_snapshot_balances_ledger_account FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT uk_snapshot_balances_snapshot_account UNIQUE (snapshot_id, account_id),
    CONSTRAINT chk_snapshot_balances_currency_len CHECK (CHAR_LENGTH(currency) = 3),
    CONSTRAINT chk_snapshot_balances_non_neg CHECK (balance_minor >= 0)
);

CREATE INDEX idx_snapshot_balances_snapshot_id ON snapshot_balances (snapshot_id);
CREATE INDEX idx_snapshot_balances_account_id ON snapshot_balances (account_id);
