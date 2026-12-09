package com.veriledger.anchoring.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Local independent file-backed WORM anchor store. Uses CREATE_NEW semantics
 * so committed anchor files cannot be overwritten through normal store APIs.
 */
@Component
public class LocalWormExternalAnchorClient implements ExternalAnchorClient {

    private static final HexFormat HEX = HexFormat.of();

    private final Path storeDirectory;
    private final ObjectMapper objectMapper;

    public LocalWormExternalAnchorClient(
            @Value("${app.anchoring.store-dir:${user.home}/.veriledger-external-anchors}") String storeDir,
            ObjectMapper objectMapper) {
        this.storeDirectory = Path.of(storeDir);
        this.objectMapper = objectMapper;
        try {
            Files.createDirectories(this.storeDirectory);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to initialize external anchor store directory: " + storeDir, ex);
        }
    }

    @Override
    public AnchorReceipt writeAuditCheckpoint(
            String checkpointCode,
            long latestSequence,
            UUID latestEventId,
            String auditChainHash,
            Instant anchoredAt) {
        Instant truncated = anchoredAt.truncatedTo(ChronoUnit.MILLIS);
        String digest = computeAuditCheckpointDigest(checkpointCode, latestSequence, latestEventId, auditChainHash, truncated);
        AuditCheckpointRecord record = new AuditCheckpointRecord(
                checkpointCode, latestSequence, latestEventId, auditChainHash, truncated, digest
        );
        String fileName = "checkpoint-" + checkpointCode + ".json";
        writeOnce(fileName, record);
        return new AnchorReceipt(fileName, digest);
    }

    @Override
    public Optional<AuditCheckpointRecord> readAuditCheckpoint(String externalStoreRef) {
        Path path = resolveSafe(externalStoreRef);
        if (!Files.exists(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(Files.readString(path, StandardCharsets.UTF_8), AuditCheckpointRecord.class));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read external audit checkpoint " + externalStoreRef, ex);
        }
    }

    @Override
    public AnchorReceipt writeMerkleRootAnchor(
            UUID snapshotId,
            String merkleRoot,
            long totalLiabilitiesMinor,
            int accountCount,
            long ledgerWatermark,
            String hashAlgorithm,
            UUID approvalReference,
            Instant anchoredAt) {
        Instant truncated = anchoredAt.truncatedTo(ChronoUnit.MILLIS);
        String digest = computeMerkleAnchorDigest(
                snapshotId, merkleRoot, totalLiabilitiesMinor, accountCount,
                ledgerWatermark, hashAlgorithm, approvalReference, truncated
        );
        MerkleAnchorRecord record = new MerkleAnchorRecord(
                snapshotId, merkleRoot, totalLiabilitiesMinor, accountCount,
                ledgerWatermark, hashAlgorithm, approvalReference, truncated, digest
        );
        String fileName = "merkle-anchor-" + snapshotId + ".json";
        writeOnce(fileName, record);
        return new AnchorReceipt(fileName, digest);
    }

    @Override
    public Optional<MerkleAnchorRecord> readMerkleRootAnchor(String externalReceiptRef) {
        Path path = resolveSafe(externalReceiptRef);
        if (!Files.exists(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(Files.readString(path, StandardCharsets.UTF_8), MerkleAnchorRecord.class));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read external Merkle anchor " + externalReceiptRef, ex);
        }
    }

    public static String computeAuditCheckpointDigest(
            String checkpointCode,
            long latestSequence,
            UUID latestEventId,
            String auditChainHash,
            Instant anchoredAt) {
        String canonical = String.join("|",
                "AUDIT_CHECKPOINT",
                checkpointCode,
                String.valueOf(latestSequence),
                latestEventId != null ? latestEventId.toString() : "NONE",
                auditChainHash,
                String.valueOf(anchoredAt.truncatedTo(ChronoUnit.MILLIS).toEpochMilli())
        );
        return sha256Hex(canonical);
    }

    public static String computeMerkleAnchorDigest(
            UUID snapshotId,
            String merkleRoot,
            long totalLiabilitiesMinor,
            int accountCount,
            long ledgerWatermark,
            String hashAlgorithm,
            UUID approvalReference,
            Instant anchoredAt) {
        String canonical = String.join("|",
                "MERKLE_ANCHOR",
                snapshotId.toString(),
                merkleRoot,
                String.valueOf(totalLiabilitiesMinor),
                String.valueOf(accountCount),
                String.valueOf(ledgerWatermark),
                hashAlgorithm,
                approvalReference.toString(),
                String.valueOf(anchoredAt.truncatedTo(ChronoUnit.MILLIS).toEpochMilli())
        );
        return sha256Hex(canonical);
    }

    private void writeOnce(String fileName, Object payload) {
        Path target = resolveSafe(fileName);
        try {
            String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
            Files.writeString(target, json, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException ex) {
            throw new IllegalStateException("External anchor WORM write failed for " + fileName, ex);
        }
    }

    private Path resolveSafe(String fileName) {
        Path resolved = storeDirectory.resolve(fileName).normalize();
        if (!resolved.startsWith(storeDirectory.normalize())) {
            throw new IllegalArgumentException("Invalid external anchor reference: " + fileName);
        }
        return resolved;
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
