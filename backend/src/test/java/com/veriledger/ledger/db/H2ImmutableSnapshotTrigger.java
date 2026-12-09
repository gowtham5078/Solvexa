package com.veriledger.ledger.db;

import org.h2.api.Trigger;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * H2 trigger mirroring PostgreSQL's {@code guard_snapshot_review_transition()} on
 * {@code financial_snapshots}: blocks deletions, blocks edits to financial fields,
 * and allows valid {@code review_status} / {@code approved_review_id} transitions only.
 */
public class H2ImmutableSnapshotTrigger implements Trigger {

    private final Map<String, Integer> columnIndices = new HashMap<>();

    @Override
    public void init(Connection conn, String schemaName, String triggerName,
                     String tableName, boolean before, int type) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT UPPER(COLUMN_NAME), ORDINAL_POSITION - 1 FROM INFORMATION_SCHEMA.COLUMNS " +
                             "WHERE UPPER(TABLE_NAME) = 'FINANCIAL_SNAPSHOTS'")) {
            while (rs.next()) {
                columnIndices.put(rs.getString(1), rs.getInt(2));
            }
        }
    }

    @Override
    public void fire(Connection conn, Object[] oldRow, Object[] newRow) throws SQLException {
        if (newRow == null) {
            throw new SQLException("financial_snapshots records cannot be deleted", "23001");
        }
        if (oldRow == null) {
            return;
        }

        // Before V8 adds REVIEW_STATUS, fall back to blocking any update on COMPLETED/FAILED
        Integer reviewIdx = columnIndices.get("REVIEW_STATUS");
        if (reviewIdx == null) {
            Integer statusIdx = columnIndices.get("STATUS");
            if (statusIdx != null) {
                Object status = oldRow[statusIdx];
                if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
                    throw new SQLException(
                            "Finalized financial_snapshots (" + status + ") are immutable: UPDATE is not permitted",
                            "23001"
                    );
                }
            }
            return;
        }

        for (Map.Entry<String, Integer> entry : columnIndices.entrySet()) {
            String col = entry.getKey();
            if ("REVIEW_STATUS".equals(col) || "APPROVED_REVIEW_ID".equals(col)) {
                continue;
            }
            int idx = entry.getValue();
            if (!Objects.equals(oldRow[idx], newRow[idx])) {
                throw new SQLException(
                        "Finalized financial_snapshots financial column " + col + " is immutable",
                        "23001"
                );
            }
        }

        Object oldReview = oldRow[reviewIdx];
        Object newReview = newRow[reviewIdx];
        if (("REJECTED".equals(oldReview) || "ELIGIBLE_FOR_PROOF".equals(oldReview))
                && !Objects.equals(oldReview, newReview)) {
            throw new SQLException(
                    "Terminal snapshot review_status (" + oldReview + ") cannot transition further",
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
