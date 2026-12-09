-- V7 (H2 test mode): Enforce immutability triggers on finalized snapshots and snapshot balances

CREATE TRIGGER trg_snapshot_balances_immutable
    BEFORE UPDATE, DELETE ON snapshot_balances
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

CREATE TRIGGER trg_financial_snapshots_immutable
    BEFORE UPDATE, DELETE ON financial_snapshots
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableSnapshotTrigger";
