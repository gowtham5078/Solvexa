package com.veriledger.anchoring.store;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Abstraction for an independent external Write-Once-Read-Many (WORM) anchor store
 * that VeriLedger cannot unilaterally rewrite.
 */
public interface ExternalAnchorClient {

    AnchorReceipt writeAuditCheckpoint(
            String checkpointCode,
            long latestSequence,
            UUID latestEventId,
            String auditChainHash,
            Instant anchoredAt
    );

    Optional<AuditCheckpointRecord> readAuditCheckpoint(String externalStoreRef);

    AnchorReceipt writeMerkleRootAnchor(
            UUID snapshotId,
            String merkleRoot,
            long totalLiabilitiesMinor,
            int accountCount,
            long ledgerWatermark,
            String hashAlgorithm,
            UUID approvalReference,
            Instant anchoredAt
    );

    Optional<MerkleAnchorRecord> readMerkleRootAnchor(String externalReceiptRef);

    default String storageTier() {
        return "LOCAL_FILE_SIMULATION";
    }

    default boolean isHardwareBackedWorm() {
        return false;
    }

    record AnchorReceipt(String externalRef, String receiptDigest) {
    }

    record AuditCheckpointRecord(
            String checkpointCode,
            long latestSequence,
            UUID latestEventId,
            String auditChainHash,
            Instant anchoredAt,
            String receiptDigest
    ) {
    }

    record MerkleAnchorRecord(
            UUID snapshotId,
            String merkleRoot,
            long totalLiabilitiesMinor,
            int accountCount,
            long ledgerWatermark,
            String hashAlgorithm,
            UUID approvalReference,
            Instant anchoredAt,
            String receiptDigest
    ) {
    }
}
