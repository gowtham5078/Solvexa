-- Milestone Overhaul: Controlled staff provisioning, account enable/lock controls,
-- and referential integrity improvements (preserving all existing rows).

ALTER TABLE users ADD COLUMN IF NOT EXISTS enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS locked BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS must_change_password BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS provisioned_by UUID NULL;
ALTER TABLE users ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE users
    ADD CONSTRAINT fk_users_provisioned_by FOREIGN KEY (provisioned_by) REFERENCES users(id);

CREATE INDEX IF NOT EXISTS idx_users_enabled ON users (enabled);

CREATE TABLE staff_invitations (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    accepted_at TIMESTAMP WITH TIME ZONE NULL,
    created_by UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_staff_invitations_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_staff_invitations_created_by FOREIGN KEY (created_by) REFERENCES users(id),
    CONSTRAINT uk_staff_invitations_token UNIQUE (token_hash),
    CONSTRAINT chk_staff_invitations_hash_len CHECK (CHAR_LENGTH(token_hash) = 64)
);

CREATE INDEX idx_staff_invitations_user ON staff_invitations (user_id);

-- Referential integrity additions aligned with V8/V11/V13
ALTER TABLE financial_snapshots
    ADD CONSTRAINT fk_snapshots_approved_review FOREIGN KEY (approved_review_id) REFERENCES audit_reviews(id);

ALTER TABLE merkle_nodes
    ADD CONSTRAINT fk_merkle_nodes_left_child FOREIGN KEY (left_child_id) REFERENCES merkle_nodes(id);

ALTER TABLE merkle_nodes
    ADD CONSTRAINT fk_merkle_nodes_right_child FOREIGN KEY (right_child_id) REFERENCES merkle_nodes(id);
