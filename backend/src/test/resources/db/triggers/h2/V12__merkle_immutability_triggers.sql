-- V12 (H2 test mode): Enforce immutability on merkle_nodes and merkle_leaves

CREATE TRIGGER trg_merkle_nodes_immutable
    BEFORE UPDATE, DELETE ON merkle_nodes
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";

CREATE TRIGGER trg_merkle_leaves_immutable
    BEFORE UPDATE, DELETE ON merkle_leaves
    FOR EACH ROW
    CALL "com.veriledger.ledger.db.H2ImmutableRecordTrigger";
