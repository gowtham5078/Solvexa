-- V10: Milestone 8 - Bank Trusted Key Registry and Ed25519 Bank Asset Attestations

CREATE TABLE bank_trusted_keys (
    id UUID PRIMARY KEY,
    institution VARCHAR(120) NOT NULL,
    key_id VARCHAR(64) NOT NULL,
    public_key_base64 TEXT NOT NULL,
    valid_from TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    revoked_at TIMESTAMP WITH TIME ZONE NULL,
    revocation_reason VARCHAR(255) NULL,
    created_by UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_bank_trusted_keys_key_id UNIQUE (key_id),
    CONSTRAINT fk_bank_trusted_keys_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT chk_bank_key_validity_window CHECK (valid_until > valid_from)
);

CREATE INDEX idx_bank_trusted_keys_institution ON bank_trusted_keys (institution);

CREATE TABLE bank_attestations (
    id UUID PRIMARY KEY,
    institution VARCHAR(120) NOT NULL,
    snapshot_id UUID NOT NULL,
    asset_amount_minor BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    available BOOLEAN NOT NULL,
    account_scope VARCHAR(120) NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    key_id VARCHAR(64) NOT NULL,
    attestation_digest VARCHAR(64) NOT NULL,
    signature TEXT NOT NULL,
    status VARCHAR(24) NOT NULL,
    rejection_reason VARCHAR(500) NULL,
    submitted_by UUID NOT NULL,
    verified_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_bank_attestations_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_bank_attestations_submitted_by FOREIGN KEY (submitted_by) REFERENCES users (id),
    CONSTRAINT chk_bank_attestations_amount_non_neg CHECK (asset_amount_minor >= 0),
    CONSTRAINT chk_bank_attestations_currency_len CHECK (CHAR_LENGTH(currency) = 3),
    CONSTRAINT chk_bank_attestations_digest_len CHECK (CHAR_LENGTH(attestation_digest) = 64),
    CONSTRAINT chk_bank_attestations_status CHECK (status IN ('ACCEPTED', 'REJECTED', 'SUPERSEDED', 'REVOKED'))
);

CREATE INDEX idx_bank_attestations_snapshot ON bank_attestations (snapshot_id, verified_at DESC);
CREATE INDEX idx_bank_attestations_status ON bank_attestations (status);
