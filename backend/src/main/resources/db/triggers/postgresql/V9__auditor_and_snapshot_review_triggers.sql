-- V9 (PostgreSQL): Enforce immutability on audit_reviews, audit_evidence, and financial fields of financial_snapshots
-- while permitting valid review_status state transitions only.

CREATE TRIGGER trg_audit_reviews_immutable
    BEFORE UPDATE OR DELETE ON audit_reviews
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE TRIGGER trg_audit_evidence_immutable
    BEFORE UPDATE OR DELETE ON audit_evidence
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE OR REPLACE FUNCTION guard_snapshot_review_transition()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'financial_snapshots records cannot be deleted'
            USING ERRCODE = 'restrict_violation';
    END IF;

    -- Financial figures and population evidence are strictly immutable
    IF NEW.id <> OLD.id
        OR NEW.currency <> OLD.currency
        OR NEW.cutoff_time <> OLD.cutoff_time
        OR NEW.ledger_watermark <> OLD.ledger_watermark
        OR NEW.account_count <> OLD.account_count
        OR NEW.total_liabilities_minor <> OLD.total_liabilities_minor
        OR NEW.total_bank_assets_minor <> OLD.total_bank_assets_minor
        OR NEW.status <> OLD.status
        OR NEW.reconciliation_passed <> OLD.reconciliation_passed
        OR NEW.supersedes_snapshot_id IS DISTINCT FROM OLD.supersedes_snapshot_id
        OR NEW.creation_reason <> OLD.creation_reason
        OR NEW.population_evidence <> OLD.population_evidence
        OR NEW.created_by <> OLD.created_by
        OR NEW.created_at <> OLD.created_at THEN
        RAISE EXCEPTION 'Finalized financial_snapshots financial fields are immutable'
            USING ERRCODE = 'restrict_violation';
    END IF;

    IF OLD.review_status IN ('REJECTED', 'ELIGIBLE_FOR_PROOF') AND NEW.review_status IS DISTINCT FROM OLD.review_status THEN
        RAISE EXCEPTION 'Terminal snapshot review_status (%) cannot transition further', OLD.review_status
            USING ERRCODE = 'restrict_violation';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_financial_snapshots_immutable ON financial_snapshots;

CREATE TRIGGER trg_financial_snapshots_immutable
    BEFORE UPDATE OR DELETE ON financial_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION guard_snapshot_review_transition();
