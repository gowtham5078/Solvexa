-- V14 (H2 test mode): Enforce append-only immutability on proof_records and proof_verifications

CREATE TRIGGER trg_proof_records_immutable
    BEFORE UPDATE, DELETE ON proof_records
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

CREATE TRIGGER trg_proof_verifications_immutable
    BEFORE UPDATE, DELETE ON proof_verifications
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";
