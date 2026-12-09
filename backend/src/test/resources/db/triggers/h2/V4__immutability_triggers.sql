-- V4 (H2 test mode): Enforce append-only immutability triggers matching PostgreSQL behavior

CREATE TRIGGER trg_ledger_entries_immutable
    BEFORE UPDATE, DELETE ON ledger_entries
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

CREATE TRIGGER trg_audit_events_immutable
    BEFORE UPDATE, DELETE ON audit_events
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

CREATE TRIGGER trg_financial_transactions_immutable
    BEFORE UPDATE, DELETE ON financial_transactions
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableTransactionTrigger";
