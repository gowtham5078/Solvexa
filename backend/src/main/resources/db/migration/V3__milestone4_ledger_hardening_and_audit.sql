-- V3: Milestone 4 - Transaction metadata linking, ledger entry currency/posting timestamp, and hash-chained audit_events

ALTER TABLE financial_transactions
    ADD COLUMN reference_info VARCHAR(255) NULL;

ALTER TABLE financial_transactions
    ADD COLUMN reversed_transaction_id UUID NULL;

ALTER TABLE financial_transactions
    ADD COLUMN corrected_from_transaction_id UUID NULL;

ALTER TABLE financial_transactions
    ADD COLUMN posted_at TIMESTAMP WITH TIME ZONE NULL;

UPDATE financial_transactions
SET posted_at = created_at
WHERE posted_at IS NULL AND status = 'COMPLETED';

ALTER TABLE financial_transactions
    ADD CONSTRAINT fk_transactions_reversed_tx
        FOREIGN KEY (reversed_transaction_id) REFERENCES financial_transactions (id);

ALTER TABLE financial_transactions
    ADD CONSTRAINT fk_transactions_corrected_from_tx
        FOREIGN KEY (corrected_from_transaction_id) REFERENCES financial_transactions (id);

ALTER TABLE financial_transactions
    ADD CONSTRAINT uk_transactions_reversed_tx UNIQUE (reversed_transaction_id);

ALTER TABLE financial_transactions
    DROP CONSTRAINT chk_transactions_type;

ALTER TABLE financial_transactions
    ADD CONSTRAINT chk_transactions_type CHECK (transaction_type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'REVERSAL'));

CREATE INDEX idx_transactions_reversed_tx_id ON financial_transactions (reversed_transaction_id);
CREATE INDEX idx_transactions_corrected_from_tx_id ON financial_transactions (corrected_from_transaction_id);

ALTER TABLE ledger_entries
    ADD COLUMN currency VARCHAR(3) NULL;

ALTER TABLE ledger_entries
    ADD COLUMN posted_at TIMESTAMP WITH TIME ZONE NULL;

UPDATE ledger_entries e
SET currency = (
    SELECT la.currency
    FROM ledger_accounts la
    WHERE la.id = e.ledger_account_id
)
WHERE e.currency IS NULL;

UPDATE ledger_entries
SET posted_at = created_at
WHERE posted_at IS NULL;

ALTER TABLE ledger_entries
    ALTER COLUMN currency SET NOT NULL;

ALTER TABLE ledger_entries
    ALTER COLUMN posted_at SET NOT NULL;

ALTER TABLE ledger_entries
    ADD CONSTRAINT chk_ledger_entries_currency_len CHECK (CHAR_LENGTH(currency) = 3);

CREATE INDEX idx_ledger_entries_currency ON ledger_entries (currency);
CREATE INDEX idx_ledger_entries_posted_at ON ledger_entries (posted_at);

CREATE TABLE audit_chain_head (
    id INTEGER PRIMARY KEY,
    latest_sequence BIGINT NOT NULL,
    latest_hash VARCHAR(64) NOT NULL,
    CONSTRAINT chk_audit_chain_head_singleton CHECK (id = 1)
);

INSERT INTO audit_chain_head (id, latest_sequence, latest_hash)
VALUES (1, 0, '0000000000000000000000000000000000000000000000000000000000000000');

CREATE TABLE audit_events (
    id UUID PRIMARY KEY,
    sequence_number BIGINT NOT NULL,
    actor_id UUID NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(64) NOT NULL,
    entity_id UUID NULL,
    event_payload TEXT NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    correlation_id VARCHAR(128) NOT NULL,
    previous_hash VARCHAR(64) NOT NULL,
    event_hash VARCHAR(64) NOT NULL,
    CONSTRAINT fk_audit_events_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    CONSTRAINT uk_audit_events_sequence UNIQUE (sequence_number),
    CONSTRAINT uk_audit_events_hash UNIQUE (event_hash),
    CONSTRAINT chk_audit_events_seq_positive CHECK (sequence_number > 0),
    CONSTRAINT chk_audit_events_prev_hash_len CHECK (CHAR_LENGTH(previous_hash) = 64),
    CONSTRAINT chk_audit_events_hash_len CHECK (CHAR_LENGTH(event_hash) = 64)
);

CREATE INDEX idx_audit_events_actor_id ON audit_events (actor_id);
CREATE INDEX idx_audit_events_entity ON audit_events (entity_type, entity_id);
CREATE INDEX idx_audit_events_occurred_at ON audit_events (occurred_at);
CREATE INDEX idx_audit_events_correlation_id ON audit_events (correlation_id);
