package com.veriledger.ledger.db;

import org.h2.api.Trigger;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * H2 trigger mirroring the PostgreSQL immutability trigger on append-only tables
 * ({@code ledger_entries} and {@code audit_events}).
 */
public class H2ImmutableRecordTrigger implements Trigger {

    private String tableName;

    @Override
    public void init(Connection conn, String schemaName, String triggerName,
                     String tableName, boolean before, int type) {
        this.tableName = tableName;
    }

    @Override
    public void fire(Connection conn, Object[] oldRow, Object[] newRow) throws SQLException {
        String operation = (newRow == null) ? "DELETE" : "UPDATE";
        throw new SQLException(
                "Table " + tableName + " is immutable/append-only: " + operation + " is not permitted",
                "23001"
        );
    }

    @Override
    public void close() {
    }

    @Override
    public void remove() {
    }
}
