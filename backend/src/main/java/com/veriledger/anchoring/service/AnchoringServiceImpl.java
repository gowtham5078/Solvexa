package com.veriledger.anchoring.service;

import com.veriledger.anchoring.dto.AnchorMerkleRootRequest;
import com.veriledger.anchoring.dto.AnchorVerificationResponse;
import com.veriledger.anchoring.dto.AuditCheckpointResponse;
import com.veriledger.anchoring.dto.ExternalAnchorResponse;
import com.veriledger.anchoring.entity.AuditCheckpoint;
import com.veriledger.anchoring.entity.ExternalAnchor;
import com.veriledger.anchoring.repository.AuditCheckpointRepository;
import com.veriledger.anchoring.repository.ExternalAnchorRepository;
import com.veriledger.anchoring.store.ExternalAnchorClient;
import com.veriledger.anchoring.store.LocalWormExternalAnchorClient;
import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.entity.AuditEvent;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.merkle.entity.MerkleTree;
import com.veriledger.merkle.repository.MerkleTreeRepository;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AnchoringServiceImpl implements AnchoringService {

    public static final String MERKLE_ROOT_ANCHOR_TYPE = "MERKLE_ROOT_COMMITMENT";
    private static final String DEFAULT_HASH_ALGORITHM = "POSEIDON-BN254-V1";

    private final AuditCheckpointRepository checkpointRepository;
    private final ExternalAnchorRepository externalAnchorRepository;
    private final AuditEventRepository auditEventRepository;
    private final FinancialSnapshotRepository snapshotRepository;
    private final MerkleTreeRepository merkleTreeRepository;
    private final AuditService auditService;
    private final ExternalAnchorClient externalAnchorClient;

    public AnchoringServiceImpl(
            AuditCheckpointRepository checkpointRepository,
            ExternalAnchorRepository externalAnchorRepository,
            AuditEventRepository auditEventRepository,
            FinancialSnapshotRepository snapshotRepository,
            MerkleTreeRepository merkleTreeRepository,
            AuditService auditService,
            ExternalAnchorClient externalAnchorClient) {
        this.checkpointRepository = checkpointRepository;
        this.externalAnchorRepository = externalAnchorRepository;
        this.auditEventRepository = auditEventRepository;
        this.snapshotRepository = snapshotRepository;
        this.merkleTreeRepository = merkleTreeRepository;
        this.auditService = auditService;
        this.externalAnchorClient = externalAnchorClient;
    }

    @Override
    @Transactional
    public AuditCheckpointResponse anchorLatestAuditCheckpoint(UUID actorUserId) {
        AuditChainVerificationResponse chain = auditService.verifyHashChain();
        if (!chain.valid()) {
            throw new BusinessException(
                    "Cannot anchor broken audit chain: " + chain.failureReason(),
                    HttpStatus.CONFLICT
            );
        }
        if (chain.latestSequence() == 0L) {
            throw new BusinessException("Cannot anchor empty audit log", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        AuditEvent latestEvent = auditEventRepository.findBySequenceNumber(chain.latestSequence())
                .orElseThrow(() -> new IllegalStateException("Latest audit event missing at sequence " + chain.latestSequence()));

        long nextIndex = checkpointRepository.count() + 1;
        String checkpointCode = String.format("AUD-%06d-%s", nextIndex, UUID.randomUUID().toString().substring(0, 6));
        Instant anchoredAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        ExternalAnchorClient.AnchorReceipt receipt = externalAnchorClient.writeAuditCheckpoint(
                checkpointCode,
                latestEvent.getSequenceNumber(),
                latestEvent.getId(),
                latestEvent.getEventHash(),
                anchoredAt
        );

        AuditCheckpoint checkpoint = checkpointRepository.save(new AuditCheckpoint(
                UUID.randomUUID(),
                checkpointCode,
                latestEvent.getSequenceNumber(),
                latestEvent.getId(),
                latestEvent.getEventHash(),
                receipt.externalRef(),
                receipt.receiptDigest(),
                anchoredAt
        ));

        auditService.recordEvent(
                actorUserId,
                "AUDIT_CHECKPOINT_ANCHORED",
                "AUDIT_CHECKPOINT",
                checkpoint.getId(),
                checkpointCode,
                Map.of(
                        "checkpointCode", checkpointCode,
                        "latestSequence", latestEvent.getSequenceNumber(),
                        "auditChainHash", latestEvent.getEventHash(),
                        "externalStoreRef", receipt.externalRef()
                )
        );

        return AuditCheckpointResponse.from(checkpoint);
    }

    @Override
    @Transactional(readOnly = true)
    public AnchorVerificationResponse checkAuditCheckpoint(UUID checkpointId) {
        AuditCheckpoint checkpoint = checkpointRepository.findById(checkpointId)
                .orElseThrow(() -> new ResourceNotFoundException("Audit checkpoint not found"));
        return evaluateAuditCheckpoint(checkpoint, checkpointId);
    }

    @Override
    @Transactional
    public AnchorVerificationResponse verifyAuditCheckpoint(UUID checkpointId) {
        AuditCheckpoint checkpoint = checkpointRepository.findById(checkpointId)
                .orElseThrow(() -> new ResourceNotFoundException("Audit checkpoint not found"));
        AnchorVerificationResponse result = evaluateAuditCheckpoint(checkpoint, checkpointId);
        checkpoint.updateVerificationStatus(result.valid());
        return result;
    }

    private AnchorVerificationResponse evaluateAuditCheckpoint(AuditCheckpoint checkpoint, UUID checkpointId) {
        var externalOpt = externalAnchorClient.readAuditCheckpoint(checkpoint.getExternalStoreRef());
        if (externalOpt.isEmpty()) {
            return AnchorVerificationResponse.mismatch(
                    checkpointId,
                    "External audit checkpoint record missing: " + checkpoint.getExternalStoreRef()
            );
        }

        ExternalAnchorClient.AuditCheckpointRecord ext = externalOpt.get();
        String recomputedDigest = LocalWormExternalAnchorClient.computeAuditCheckpointDigest(
                ext.checkpointCode(),
                ext.latestSequence(),
                ext.latestEventId(),
                ext.auditChainHash(),
                ext.anchoredAt()
        );
        if (!recomputedDigest.equals(ext.receiptDigest()) || !ext.receiptDigest().equals(checkpoint.getReceiptDigest())) {
            return AnchorVerificationResponse.mismatch(
                    checkpointId,
                    "External checkpoint receipt digest mismatch"
            );
        }

        AuditChainVerificationResponse chain = auditService.verifyHashChain();
        if (!chain.valid()) {
            return AnchorVerificationResponse.mismatch(
                    checkpointId,
                    "Internal audit hash chain invalid: " + chain.failureReason()
            );
        }

        var eventAtSeqOpt = auditEventRepository.findBySequenceNumber(ext.latestSequence());
        if (eventAtSeqOpt.isEmpty()) {
            return AnchorVerificationResponse.mismatch(
                    checkpointId,
                    "Audit event at anchored sequence " + ext.latestSequence() + " is missing from database"
            );
        }

        AuditEvent dbEvent = eventAtSeqOpt.get();
        if (!dbEvent.getEventHash().equals(ext.auditChainHash())
                || !dbEvent.getEventHash().equals(checkpoint.getAuditChainHash())) {
            return AnchorVerificationResponse.mismatch(
                    checkpointId,
                    "External checkpoint mismatch at sequence " + ext.latestSequence()
                            + ": audit history was rewritten (expected hash " + ext.auditChainHash()
                            + ", found " + dbEvent.getEventHash() + ")"
            );
        }

        return AnchorVerificationResponse.ok(
                checkpointId,
                "Audit checkpoint " + checkpoint.getCheckpointCode() + " matches external WORM anchor"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditCheckpointResponse> listAuditCheckpoints() {
        return checkpointRepository.findAllByOrderByAnchoredAtDesc().stream()
                .map(AuditCheckpointResponse::from)
                .toList();
    }

    @Override
    @Transactional
    public ExternalAnchorResponse anchorSnapshotMerkleRoot(UUID actorUserId, AnchorMerkleRootRequest request) {
        FinancialSnapshot snapshot = snapshotRepository.findById(request.snapshotId())
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        if (snapshot.getReviewStatus() != SnapshotReviewStatus.APPROVED
                && snapshot.getReviewStatus() != SnapshotReviewStatus.ELIGIBLE_FOR_PROOF) {
            throw new BusinessException(
                    "Only auditor-approved snapshots can be externally anchored (current reviewStatus: "
                            + snapshot.getReviewStatus() + ")",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }
        if (snapshot.getApprovedReviewId() == null) {
            throw new BusinessException("Snapshot is missing auditor approval reference", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (externalAnchorRepository.findBySnapshotIdAndAnchorType(snapshot.getId(), MERKLE_ROOT_ANCHOR_TYPE).isPresent()) {
            throw new BusinessException("Snapshot Merkle root is already anchored", HttpStatus.CONFLICT);
        }

        String normalizedRoot = request.merkleRoot().trim().toLowerCase(Locale.ROOT);
        MerkleTree committedTree = merkleTreeRepository.findBySnapshotId(snapshot.getId())
                .orElseThrow(() -> new BusinessException(
                        "Cannot anchor Merkle root before Merkle Sum Tree is built for snapshot " + snapshot.getId(),
                        HttpStatus.UNPROCESSABLE_ENTITY
                ));
        if (!committedTree.getRootHash().equalsIgnoreCase(normalizedRoot)
                || committedTree.getRootSumMinor() != snapshot.getTotalLiabilitiesMinor()) {
            throw new BusinessException(
                    "Submitted Merkle root does not match committed snapshot Merkle Sum Tree",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }
        String algorithm = (request.hashAlgorithm() == null || request.hashAlgorithm().isBlank())
                ? DEFAULT_HASH_ALGORITHM
                : request.hashAlgorithm().trim();
        Instant anchoredAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        ExternalAnchorClient.AnchorReceipt receipt = externalAnchorClient.writeMerkleRootAnchor(
                snapshot.getId(),
                normalizedRoot,
                snapshot.getTotalLiabilitiesMinor(),
                snapshot.getAccountCount(),
                snapshot.getLedgerWatermark(),
                algorithm,
                snapshot.getApprovedReviewId(),
                anchoredAt
        );

        ExternalAnchor anchor = externalAnchorRepository.save(new ExternalAnchor(
                UUID.randomUUID(),
                snapshot.getId(),
                MERKLE_ROOT_ANCHOR_TYPE,
                normalizedRoot,
                snapshot.getTotalLiabilitiesMinor(),
                snapshot.getAccountCount(),
                snapshot.getLedgerWatermark(),
                algorithm,
                snapshot.getApprovedReviewId(),
                receipt.externalRef(),
                receipt.receiptDigest(),
                anchoredAt
        ));

        auditService.recordEvent(
                actorUserId,
                "MERKLE_ROOT_ANCHORED",
                "EXTERNAL_ANCHOR",
                anchor.getId(),
                snapshot.getId().toString(),
                Map.of(
                        "snapshotId", snapshot.getId().toString(),
                        "merkleRoot", normalizedRoot,
                        "totalLiabilitiesMinor", snapshot.getTotalLiabilitiesMinor(),
                        "accountCount", snapshot.getAccountCount(),
                        "ledgerWatermark", snapshot.getLedgerWatermark(),
                        "approvalReference", snapshot.getApprovedReviewId().toString(),
                        "externalReceiptRef", receipt.externalRef()
                )
        );

        return ExternalAnchorResponse.from(anchor);
    }

    @Override
    @Transactional(readOnly = true)
    public AnchorVerificationResponse checkSnapshotMerkleAnchor(UUID snapshotId, String candidateMerkleRoot) {
        ExternalAnchor anchor = externalAnchorRepository
                .findBySnapshotIdAndAnchorType(snapshotId, MERKLE_ROOT_ANCHOR_TYPE)
                .orElseThrow(() -> new ResourceNotFoundException("External Merkle anchor not found for snapshot"));
        return evaluateMerkleAnchor(anchor, snapshotId, candidateMerkleRoot);
    }

    @Override
    @Transactional
    public AnchorVerificationResponse verifySnapshotMerkleAnchor(UUID snapshotId, String candidateMerkleRoot) {
        ExternalAnchor anchor = externalAnchorRepository
                .findBySnapshotIdAndAnchorType(snapshotId, MERKLE_ROOT_ANCHOR_TYPE)
                .orElseThrow(() -> new ResourceNotFoundException("External Merkle anchor not found for snapshot"));

        AnchorVerificationResponse response = evaluateMerkleAnchor(anchor, snapshotId, candidateMerkleRoot);
        anchor.updateVerificationStatus(response.valid());
        return response;
    }

    private AnchorVerificationResponse evaluateMerkleAnchor(
            ExternalAnchor anchor,
            UUID snapshotId,
            String candidateMerkleRoot) {
        var externalOpt = externalAnchorClient.readMerkleRootAnchor(anchor.getExternalReceiptRef());
        if (externalOpt.isEmpty()) {
            return AnchorVerificationResponse.mismatch(
                    anchor.getId(),
                    "External Merkle anchor receipt missing: " + anchor.getExternalReceiptRef()
            );
        }

        ExternalAnchorClient.MerkleAnchorRecord ext = externalOpt.get();
        String recomputedDigest = LocalWormExternalAnchorClient.computeMerkleAnchorDigest(
                ext.snapshotId(),
                ext.merkleRoot(),
                ext.totalLiabilitiesMinor(),
                ext.accountCount(),
                ext.ledgerWatermark(),
                ext.hashAlgorithm(),
                ext.approvalReference(),
                ext.anchoredAt()
        );
        if (!recomputedDigest.equals(ext.receiptDigest()) || !ext.receiptDigest().equals(anchor.getReceiptDigest())) {
            return AnchorVerificationResponse.mismatch(anchor.getId(), "External Merkle anchor receipt digest mismatch");
        }

        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
        if (snapshot.getTotalLiabilitiesMinor() != ext.totalLiabilitiesMinor()
                || snapshot.getAccountCount() != ext.accountCount()
                || snapshot.getLedgerWatermark() != ext.ledgerWatermark()) {
            return AnchorVerificationResponse.mismatch(
                    anchor.getId(),
                    "Snapshot metadata does not match externally anchored commitment"
            );
        }

        String normalizedCandidate = candidateMerkleRoot != null
                ? candidateMerkleRoot.trim().toLowerCase(Locale.ROOT)
                : anchor.getMerkleRoot();

        if (!ext.merkleRoot().equalsIgnoreCase(anchor.getMerkleRoot())
                || !ext.merkleRoot().equalsIgnoreCase(normalizedCandidate)) {
            return AnchorVerificationResponse.mismatch(
                    anchor.getId(),
                    "External Merkle root mismatch: expected " + ext.merkleRoot() + ", got " + normalizedCandidate
            );
        }

        return AnchorVerificationResponse.ok(anchor.getId(), "Merkle root matches external anchor");
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExternalAnchorResponse> listExternalAnchors() {
        return externalAnchorRepository.findAllByOrderByAnchoredAtDesc().stream()
                .map(ExternalAnchorResponse::from)
                .toList();
    }
}
