-- V14 (PostgreSQL): Enforce append-only immutability on proof_records and proof_verifications

CREATE TRIGGER trg_proof_records_immutable
    BEFORE UPDATE OR DELETE ON proof_records
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE TRIGGER trg_proof_verifications_immutable
    BEFORE UPDATE OR DELETE ON proof_verifications
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();
