-- Section 16: Hardened Bank Key Lifecycle, Token Versioning, Performance Indexes & Consumer DLT Tracking

-- 1. User session token versioning & brute-force lockout protection
ALTER TABLE users ADD COLUMN IF NOT EXISTS token_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN IF NOT EXISTS failed_login_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN IF NOT EXISTS locked_until TIMESTAMP WITH TIME ZONE;

-- 2. Full lifecycle columns on bank_trusted_keys
ALTER TABLE bank_trusted_keys ADD COLUMN IF NOT EXISTS status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE bank_trusted_keys ADD COLUMN IF NOT EXISTS algorithm VARCHAR(32) NOT NULL DEFAULT 'Ed25519';
ALTER TABLE bank_trusted_keys ADD COLUMN IF NOT EXISTS replacement_key_id VARCHAR(64);
ALTER TABLE bank_trusted_keys ADD COLUMN IF NOT EXISTS last_used_at TIMESTAMP WITH TIME ZONE;

UPDATE bank_trusted_keys
SET status = 'REVOKED'
WHERE revoked = TRUE AND status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_bank_keys_institution_status
    ON bank_trusted_keys (institution, status);

-- 3. Verification key SHA-256 pinning on proof records (nullable for pre-V16 rows)
ALTER TABLE proof_records ADD COLUMN IF NOT EXISTS vkey_sha256 VARCHAR(64);

-- 4. Consumer DLT resolution tracking
ALTER TABLE consumer_failure_logs ADD COLUMN IF NOT EXISTS resolved BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE consumer_failure_logs ADD COLUMN IF NOT EXISTS resolved_at TIMESTAMP WITH TIME ZONE;

-- 5. Composite performance indexes for ledger watermark reconciliation and filtered transaction queries
CREATE INDEX IF NOT EXISTS idx_ledger_entries_acc_side_seq
    ON ledger_entries (ledger_account_id, entry_side, ledger_sequence);

CREATE INDEX IF NOT EXISTS idx_ledger_entries_curr_seq
    ON ledger_entries (currency, ledger_sequence);

CREATE INDEX IF NOT EXISTS idx_transactions_status_created
    ON financial_transactions (status, created_at);

CREATE INDEX IF NOT EXISTS idx_transactions_type_status_created
    ON financial_transactions (transaction_type, status, created_at);
