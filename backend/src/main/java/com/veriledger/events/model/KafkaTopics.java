package com.veriledger.events.model;

public final class KafkaTopics {

    public static final String TRANSACTION_EVENTS = "transaction-events";
    public static final String LEDGER_EVENTS = "ledger-events";
    public static final String RECONCILIATION_EVENTS = "reconciliation-events";
    public static final String SNAPSHOT_EVENTS = "snapshot-events";
    public static final String AUDIT_EVENTS = "audit-events";
    public static final String ATTESTATION_EVENTS = "attestation-events";
    public static final String PROOF_EVENTS = "proof-events";

    public static final String TRANSACTION_EVENTS_DLT = TRANSACTION_EVENTS + ".DLT";
    public static final String LEDGER_EVENTS_DLT = LEDGER_EVENTS + ".DLT";
    public static final String RECONCILIATION_EVENTS_DLT = RECONCILIATION_EVENTS + ".DLT";
    public static final String SNAPSHOT_EVENTS_DLT = SNAPSHOT_EVENTS + ".DLT";
    public static final String AUDIT_EVENTS_DLT = AUDIT_EVENTS + ".DLT";
    public static final String ATTESTATION_EVENTS_DLT = ATTESTATION_EVENTS + ".DLT";
    public static final String PROOF_EVENTS_DLT = PROOF_EVENTS + ".DLT";

    private KafkaTopics() {
    }
}
