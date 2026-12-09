-- V7 (PostgreSQL): Enforce immutability on finalized financial_snapshots and snapshot_balances,
-- and sync ledger_entry_seq after any backfilled rows.

SELECT setval(
    'ledger_entry_seq',
    COALESCE((SELECT MAX(ledger_sequence) FROM ledger_entries), 0) + 1,
    false
);

CREATE TRIGGER trg_snapshot_balances_immutable
    BEFORE UPDATE OR DELETE ON snapshot_balances
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE OR REPLACE FUNCTION reject_finalized_snapshot_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'FAILED') THEN
        RAISE EXCEPTION 'Finalized financial_snapshots (%) are immutable: % is not permitted', OLD.status, TG_OP
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_financial_snapshots_immutable
    BEFORE UPDATE OR DELETE ON financial_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_finalized_snapshot_mutation();
