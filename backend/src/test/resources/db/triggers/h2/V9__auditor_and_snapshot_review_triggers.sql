-- V9 (H2 test mode): Enforce immutability on audit_reviews, audit_evidence, and snapshot financial fields

CREATE TRIGGER trg_audit_reviews_immutable
    BEFORE UPDATE, DELETE ON audit_reviews
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

CREATE TRIGGER trg_audit_evidence_immutable
    BEFORE UPDATE, DELETE ON audit_evidence
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

DROP TRIGGER IF EXISTS trg_financial_snapshots_immutable;

CREATE TRIGGER trg_financial_snapshots_immutable
    BEFORE UPDATE, DELETE ON financial_snapshots
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableSnapshotTrigger";
