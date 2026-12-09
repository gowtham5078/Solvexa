-- V4 (PostgreSQL): Enforce append-only immutability on posted ledger entries, completed transactions, and audit events

CREATE OR REPLACE FUNCTION reject_immutable_record_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Table % is immutable/append-only: % is not permitted', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_immutable
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE TRIGGER trg_audit_events_immutable
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE OR REPLACE FUNCTION reject_completed_transaction_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF OLD.status = 'COMPLETED' THEN
        RAISE EXCEPTION 'Completed financial_transactions records are immutable: % is not permitted', TG_OP
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_financial_transactions_immutable
    BEFORE UPDATE OR DELETE ON financial_transactions
    FOR EACH ROW
    EXECUTE FUNCTION reject_completed_transaction_mutation();

REVOKE UPDATE, DELETE ON TABLE ledger_entries, audit_events FROM PUBLIC;
