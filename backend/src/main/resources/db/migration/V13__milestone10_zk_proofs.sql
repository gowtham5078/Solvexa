-- V13: Milestone 10 - Zero-knowledge solvency proof engine & circuit versioning

CREATE TABLE circuit_versions (
    id UUID PRIMARY KEY,
    circuit_version VARCHAR(64) NOT NULL,
    vkey_version VARCHAR(64) NOT NULL,
    proof_protocol VARCHAR(32) NOT NULL,
    public_input_schema_version VARCHAR(32) NOT NULL,
    tree_depth INTEGER NOT NULL,
    max_leaves INTEGER NOT NULL,
    vkey_sha256 VARCHAR(64) NOT NULL,
    verification_key_json TEXT NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_circuit_versions_circuit UNIQUE (circuit_version),
    CONSTRAINT uk_circuit_versions_vkey UNIQUE (vkey_version),
    CONSTRAINT chk_circuit_versions_depth CHECK (tree_depth >= 1),
    CONSTRAINT chk_circuit_versions_leaves CHECK (max_leaves >= 2),
    CONSTRAINT chk_circuit_versions_sha_len CHECK (CHAR_LENGTH(vkey_sha256) = 64)
);

CREATE TABLE proof_records (
    id UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL,
    merkle_tree_id UUID NOT NULL,
    attestation_id UUID NOT NULL,
    circuit_version VARCHAR(64) NOT NULL,
    vkey_version VARCHAR(64) NOT NULL,
    proof_protocol VARCHAR(32) NOT NULL,
    public_input_schema_version VARCHAR(32) NOT NULL,
    merkle_root VARCHAR(64) NOT NULL,
    attestation_digest VARCHAR(64) NOT NULL,
    total_liabilities_minor BIGINT NOT NULL,
    attested_assets_minor BIGINT NOT NULL,
    solvent BOOLEAN NOT NULL,
    status VARCHAR(32) NOT NULL,
    proof_json TEXT NOT NULL,
    public_inputs_json TEXT NOT NULL,
    proof_hash VARCHAR(64) NOT NULL,
    generation_time_ms BIGINT NOT NULL,
    generated_by UUID NOT NULL,
    generated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_proof_records_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_proof_records_tree FOREIGN KEY (merkle_tree_id) REFERENCES merkle_trees (id),
    CONSTRAINT fk_proof_records_attestation FOREIGN KEY (attestation_id) REFERENCES bank_attestations (id),
    CONSTRAINT fk_proof_records_generated_by FOREIGN KEY (generated_by) REFERENCES users (id),
    CONSTRAINT chk_proof_records_liabilities CHECK (total_liabilities_minor >= 0),
    CONSTRAINT chk_proof_records_assets CHECK (attested_assets_minor >= 0),
    CONSTRAINT chk_proof_records_hash_len CHECK (CHAR_LENGTH(proof_hash) = 64),
    CONSTRAINT chk_proof_records_status CHECK (status IN ('GENERATED', 'VERIFIED_SOLVENT', 'VERIFIED_NOT_SOLVENT', 'INVALID_PROOF', 'FAILED'))
);

CREATE INDEX idx_proof_records_snapshot ON proof_records (snapshot_id, generated_at DESC);

CREATE TABLE proof_verifications (
    id UUID PRIMARY KEY,
    proof_id UUID NULL,
    snapshot_id UUID NULL,
    circuit_version VARCHAR(64) NOT NULL,
    vkey_version VARCHAR(64) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    cryptographically_valid BOOLEAN NOT NULL,
    solvent BOOLEAN NOT NULL,
    details VARCHAR(500) NOT NULL,
    verified_by UUID NOT NULL,
    verified_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_proof_verifications_proof FOREIGN KEY (proof_id) REFERENCES proof_records (id),
    CONSTRAINT fk_proof_verifications_user FOREIGN KEY (verified_by) REFERENCES users (id),
    CONSTRAINT chk_proof_verifications_outcome CHECK (outcome IN ('VERIFIED_SOLVENT', 'VERIFIED_NOT_SOLVENT', 'INVALID_PROOF', 'MISSING_ATTESTATION', 'STALE_SNAPSHOT'))
);

CREATE INDEX idx_proof_verifications_proof ON proof_verifications (proof_id, verified_at DESC);
