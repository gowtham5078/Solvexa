-- V18 (PostgreSQL): Enforce partial unique index for active accepted bank attestations,
-- append-only Merkle tree metadata immutability, and delete protection on audit/key/anchor trails.

CREATE UNIQUE INDEX IF NOT EXISTS uk_bank_attestations_one_accepted_per_snapshot
    ON bank_attestations (snapshot_id)
    WHERE status = 'ACCEPTED';

CREATE TRIGGER trg_merkle_trees_immutable
    BEFORE UPDATE OR DELETE ON merkle_trees
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE OR REPLACE FUNCTION reject_record_delete()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Records in % cannot be deleted (append-only audit requirement)', TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_bank_trusted_keys_no_delete
    BEFORE DELETE ON bank_trusted_keys
    FOR EACH ROW
    EXECUTE FUNCTION reject_record_delete();

CREATE TRIGGER trg_audit_checkpoints_no_delete
    BEFORE DELETE ON audit_checkpoints
    FOR EACH ROW
    EXECUTE FUNCTION reject_record_delete();

CREATE TRIGGER trg_external_anchors_no_delete
    BEFORE DELETE ON external_anchors
    FOR EACH ROW
    EXECUTE FUNCTION reject_record_delete();
