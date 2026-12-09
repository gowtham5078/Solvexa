-- V8: Milestone 7 - Independent auditor workflow, completeness evidence, and external anchoring

ALTER TABLE financial_snapshots
    ADD COLUMN review_status VARCHAR(32) NOT NULL DEFAULT 'RECONCILED';

ALTER TABLE financial_snapshots
    ADD COLUMN approved_review_id UUID NULL;

ALTER TABLE financial_snapshots
    ADD CONSTRAINT chk_snapshots_review_status CHECK (
        review_status IN (
            'CREATED',
            'RECONCILED',
            'UNDER_EXTERNAL_REVIEW',
            'APPROVED',
            'REJECTED',
            'ELIGIBLE_FOR_PROOF'
        )
    );

CREATE TABLE auditor_assignments (
    id UUID PRIMARY KEY,
    auditor_id UUID NOT NULL,
    snapshot_id UUID NOT NULL,
    status VARCHAR(24) NOT NULL,
    assigned_by UUID NOT NULL,
    assigned_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_auditor_assignments_auditor FOREIGN KEY (auditor_id) REFERENCES users (id),
    CONSTRAINT fk_auditor_assignments_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_auditor_assignments_assigned_by FOREIGN KEY (assigned_by) REFERENCES users (id),
    CONSTRAINT uk_auditor_assignments_auditor_snapshot UNIQUE (auditor_id, snapshot_id),
    CONSTRAINT chk_auditor_assignments_status CHECK (status IN ('ASSIGNED', 'IN_REVIEW', 'COMPLETED'))
);

CREATE INDEX idx_auditor_assignments_auditor ON auditor_assignments (auditor_id, assigned_at DESC);
CREATE INDEX idx_auditor_assignments_snapshot ON auditor_assignments (snapshot_id);

CREATE TABLE audit_reviews (
    id UUID PRIMARY KEY,
    assignment_id UUID NOT NULL,
    snapshot_id UUID NOT NULL,
    auditor_id UUID NOT NULL,
    decision VARCHAR(20) NOT NULL,
    findings TEXT NOT NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_audit_reviews_assignment FOREIGN KEY (assignment_id) REFERENCES auditor_assignments (id),
    CONSTRAINT fk_audit_reviews_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_audit_reviews_auditor FOREIGN KEY (auditor_id) REFERENCES users (id),
    CONSTRAINT uk_audit_reviews_assignment UNIQUE (assignment_id),
    CONSTRAINT chk_audit_reviews_decision CHECK (decision IN ('APPROVED', 'REJECTED'))
);

CREATE INDEX idx_audit_reviews_snapshot ON audit_reviews (snapshot_id);

CREATE TABLE audit_evidence (
    id UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL,
    review_id UUID NULL,
    evidence_type VARCHAR(48) NOT NULL,
    evidence_reference VARCHAR(255) NOT NULL,
    content_digest VARCHAR(64) NOT NULL,
    summary TEXT NOT NULL,
    submitted_by UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_audit_evidence_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_audit_evidence_review FOREIGN KEY (review_id) REFERENCES audit_reviews (id),
    CONSTRAINT fk_audit_evidence_submitted_by FOREIGN KEY (submitted_by) REFERENCES users (id),
    CONSTRAINT chk_audit_evidence_type CHECK (
        evidence_type IN (
            'ACCOUNT_REGISTRY_COMPARISON',
            'LEDGER_TRANSACTION_RECONCILIATION',
            'CUSTOMER_TRANSACTION_RECEIPTS',
            'BANK_STATEMENTS',
            'EXCEPTION_REPORTS',
            'POPULATION_WATERMARK_PROOF'
        )
    ),
    CONSTRAINT chk_audit_evidence_digest_len CHECK (CHAR_LENGTH(content_digest) = 64)
);

CREATE INDEX idx_audit_evidence_snapshot ON audit_evidence (snapshot_id, created_at ASC);

CREATE TABLE audit_checkpoints (
    id UUID PRIMARY KEY,
    checkpoint_code VARCHAR(64) NOT NULL,
    latest_sequence BIGINT NOT NULL,
    latest_event_id UUID NULL,
    audit_chain_hash VARCHAR(64) NOT NULL,
    external_store_ref VARCHAR(255) NOT NULL,
    receipt_digest VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    anchored_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_audit_checkpoints_code UNIQUE (checkpoint_code),
    CONSTRAINT chk_audit_checkpoints_seq_non_neg CHECK (latest_sequence >= 0),
    CONSTRAINT chk_audit_checkpoints_hash_len CHECK (CHAR_LENGTH(audit_chain_hash) = 64),
    CONSTRAINT chk_audit_checkpoints_status CHECK (status IN ('ANCHORED', 'VERIFIED', 'MISMATCH'))
);

CREATE INDEX idx_audit_checkpoints_anchored_at ON audit_checkpoints (anchored_at DESC);

CREATE TABLE external_anchors (
    id UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL,
    anchor_type VARCHAR(40) NOT NULL,
    merkle_root VARCHAR(64) NOT NULL,
    total_liabilities_minor BIGINT NOT NULL,
    account_count INTEGER NOT NULL,
    ledger_watermark BIGINT NOT NULL,
    hash_algorithm VARCHAR(48) NOT NULL,
    approval_reference UUID NOT NULL,
    external_receipt_ref VARCHAR(255) NOT NULL,
    receipt_digest VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    anchored_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_external_anchors_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_external_anchors_approval FOREIGN KEY (approval_reference) REFERENCES audit_reviews (id),
    CONSTRAINT uk_external_anchors_snapshot_type UNIQUE (snapshot_id, anchor_type),
    CONSTRAINT chk_external_anchors_root_len CHECK (CHAR_LENGTH(merkle_root) = 64),
    CONSTRAINT chk_external_anchors_status CHECK (status IN ('ANCHORED', 'VERIFIED', 'MISMATCH'))
);

CREATE INDEX idx_external_anchors_snapshot ON external_anchors (snapshot_id);
