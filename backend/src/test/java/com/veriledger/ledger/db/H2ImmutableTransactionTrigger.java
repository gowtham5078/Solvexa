package com.veriledger.ledger.db;

import org.h2.api.Trigger;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * H2 trigger mirroring the PostgreSQL immutability trigger on completed
 * {@code financial_transactions} rows.
 */
public class H2ImmutableTransactionTrigger implements Trigger {

    private int statusColumnIndex = 6;

    @Override
    public void init(Connection conn, String schemaName, String triggerName,
                     String tableName, boolean before, int type) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT ORDINAL_POSITION - 1 FROM INFORMATION_SCHEMA.COLUMNS " +
                             "WHERE UPPER(TABLE_NAME) = 'FINANCIAL_TRANSACTIONS' AND UPPER(COLUMN_NAME) = 'STATUS'")) {
            if (rs.next()) {
                statusColumnIndex = rs.getInt(1);
            }
        }
    }

    @Override
    public void fire(Connection conn, Object[] oldRow, Object[] newRow) throws SQLException {
        if (oldRow != null && statusColumnIndex < oldRow.length && "COMPLETED".equals(oldRow[statusColumnIndex])) {
            String operation = (newRow == null) ? "DELETE" : "UPDATE";
            throw new SQLException(
                    "Completed financial_transactions records are immutable: " + operation + " is not permitted",
                    "23001"
            );
        }
    }

    @Override
    public void close() {
    }

    @Override
    public void remove() {
    }
}
