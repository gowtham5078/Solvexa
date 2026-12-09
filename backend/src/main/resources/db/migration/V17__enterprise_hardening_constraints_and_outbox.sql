-- V17: Enterprise hardening constraints, verification key pinning on verifications,
-- outbox worker claim leases, and relational integrity guards (H2 & PostgreSQL compatible).

ALTER TABLE proof_verifications
    ADD COLUMN IF NOT EXISTS vkey_sha256 VARCHAR(64);

ALTER TABLE proof_verifications
    ADD CONSTRAINT fk_proof_verifications_snapshot
    FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id);

ALTER TABLE audit_checkpoints
    ADD CONSTRAINT fk_audit_checkpoints_event
    FOREIGN KEY (latest_event_id) REFERENCES audit_events (id);

ALTER TABLE bank_trusted_keys
    ADD CONSTRAINT chk_bank_trusted_keys_status
    CHECK (status IN ('PENDING', 'ACTIVE', 'EXPIRED', 'REVOKED', 'COMPROMISED', 'SUPERSEDED'));

ALTER TABLE proof_records
    ADD CONSTRAINT chk_proof_records_vkey_sha_len
    CHECK (vkey_sha256 IS NULL OR CHAR_LENGTH(vkey_sha256) = 64);

ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS claim_token VARCHAR(64);

ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS claimed_until TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_outbox_claim_poll
    ON outbox_events (status, next_attempt_at, claimed_until);
