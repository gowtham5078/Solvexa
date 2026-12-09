-- V12 (PostgreSQL): Enforce immutability on merkle_nodes and merkle_leaves

CREATE TRIGGER trg_merkle_nodes_immutable
    BEFORE UPDATE OR DELETE ON merkle_nodes
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();

CREATE TRIGGER trg_merkle_leaves_immutable
    BEFORE UPDATE OR DELETE ON merkle_leaves
    FOR EACH ROW
    EXECUTE FUNCTION reject_immutable_record_mutation();
