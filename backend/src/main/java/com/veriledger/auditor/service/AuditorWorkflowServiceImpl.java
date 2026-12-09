package com.veriledger.auditor.service;

import com.veriledger.audit.service.AuditService;
import com.veriledger.auditor.dto.AssignAuditorRequest;
import com.veriledger.auditor.dto.AttachEvidenceRequest;
import com.veriledger.auditor.dto.AuditEvidenceResponse;
import com.veriledger.auditor.dto.AuditReviewResponse;
import com.veriledger.auditor.dto.AuditorAssignmentResponse;
import com.veriledger.auditor.dto.SubmitAuditReviewRequest;
import com.veriledger.auditor.entity.AuditEvidence;
import com.veriledger.auditor.entity.AuditReview;
import com.veriledger.auditor.entity.AuditorAssignment;
import com.veriledger.auditor.entity.EvidenceType;
import com.veriledger.auditor.entity.ReviewDecision;
import com.veriledger.auditor.repository.AuditEvidenceRepository;
import com.veriledger.auditor.repository.AuditReviewRepository;
import com.veriledger.auditor.repository.AuditorAssignmentRepository;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.common.metrics.VeriLedgerMetrics;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxService;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.ledger.service.LedgerService;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.redis.RedisConfig;
import com.veriledger.snapshot.dto.SnapshotResponse;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.entity.SnapshotStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import com.veriledger.snapshot.service.SnapshotService;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuditorWorkflowServiceImpl implements AuditorWorkflowService {

    private static final HexFormat HEX = HexFormat.of();

    private final AuditorAssignmentRepository assignmentRepository;
    private final AuditReviewRepository reviewRepository;
    private final AuditEvidenceRepository evidenceRepository;
    private final FinancialSnapshotRepository snapshotRepository;
    private final UserRepository userRepository;
    private final SnapshotService snapshotService;
    private final LedgerService ledgerService;
    private final AuditService auditService;
    private final OutboxService outboxService;
    private final VeriLedgerMetrics metrics;
    private final DashboardCacheInvalidator cacheInvalidator;

    public AuditorWorkflowServiceImpl(
            AuditorAssignmentRepository assignmentRepository,
            AuditReviewRepository reviewRepository,
            AuditEvidenceRepository evidenceRepository,
            FinancialSnapshotRepository snapshotRepository,
            UserRepository userRepository,
            SnapshotService snapshotService,
            LedgerService ledgerService,
            AuditService auditService,
            OutboxService outboxService,
            VeriLedgerMetrics metrics,
            DashboardCacheInvalidator cacheInvalidator) {
        this.assignmentRepository = assignmentRepository;
        this.reviewRepository = reviewRepository;
        this.evidenceRepository = evidenceRepository;
        this.snapshotRepository = snapshotRepository;
        this.userRepository = userRepository;
        this.snapshotService = snapshotService;
        this.ledgerService = ledgerService;
        this.auditService = auditService;
        this.outboxService = outboxService;
        this.metrics = metrics;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Override
    @Transactional
    public AuditorAssignmentResponse assignAuditor(UUID adminUserId, AssignAuditorRequest request) {
        FinancialSnapshot snapshot = snapshotRepository.findById(request.snapshotId())
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        if (snapshot.getStatus() != SnapshotStatus.COMPLETED || !snapshot.isReconciliationPassed()) {
            throw new BusinessException(
                    "Only reconciled COMPLETED snapshots can be assigned for external audit",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }
        if (snapshot.getReviewStatus() != SnapshotReviewStatus.RECONCILED) {
            throw new BusinessException(
                    "Snapshot reviewStatus must be RECONCILED to assign auditor (current: "
                            + snapshot.getReviewStatus() + ")",
                    HttpStatus.CONFLICT
            );
        }

        User auditor = userRepository.findById(request.auditorId())
                .orElseThrow(() -> new ResourceNotFoundException("Auditor user not found"));
        if (auditor.getRole() != Role.AUDITOR) {
            throw new BusinessException("Target user must have AUDITOR role", HttpStatus.BAD_REQUEST);
        }
        if (assignmentRepository.existsByAuditorIdAndSnapshotId(auditor.getId(), snapshot.getId())) {
            throw new BusinessException("Auditor is already assigned to this snapshot", HttpStatus.CONFLICT);
        }

        AuditorAssignment assignment = assignmentRepository.save(new AuditorAssignment(
                UUID.randomUUID(), auditor.getId(), snapshot.getId(), adminUserId
        ));
        snapshot.markUnderExternalReview();
        snapshotRepository.save(snapshot);

        auditService.recordEvent(
                adminUserId,
                "AUDITOR_ASSIGNED",
                "SNAPSHOT",
                snapshot.getId(),
                assignment.getId().toString(),
                Map.of(
                        "assignmentId", assignment.getId().toString(),
                        "auditorId", auditor.getId().toString(),
                        "snapshotId", snapshot.getId().toString()
                )
        );
        cacheInvalidator.evictAuditorDashboardAfterCommit(auditor.getId());

        return AuditorAssignmentResponse.from(assignment, snapshot.getReviewStatus());
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = RedisConfig.CACHE_AUDITOR_DASHBOARD, key = "'dashboard:auditor:' + #auditorId")
    public List<AuditorAssignmentResponse> getAssignmentsForAuditor(UUID auditorId) {
        return assignmentRepository.findAllByAuditorIdOrderByAssignedAtDesc(auditorId).stream()
                .map(a -> {
                    SnapshotReviewStatus status = snapshotRepository.findById(a.getSnapshotId())
                            .map(FinancialSnapshot::getReviewStatus)
                            .orElse(SnapshotReviewStatus.CREATED);
                    return AuditorAssignmentResponse.from(a, status);
                })
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserResponse> listAvailableAuditors() {
        return userRepository.findAllByRoleOrderByNameAsc(Role.AUDITOR).stream()
                .map(UserResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SnapshotResponse getAssignedSnapshot(UUID userId, Role role, UUID snapshotId) {
        enforceAccess(userId, role, snapshotId);
        SnapshotResponse raw = snapshotService.getSnapshotById(snapshotId);
        if (role == Role.AUDITOR) {
            return new SnapshotResponse(
                    raw.id(), raw.currency(), raw.cutoffTime(), raw.ledgerWatermark(),
                    raw.accountCount(), raw.totalLiabilitiesMinor(), raw.totalBankAssetsMinor(),
                    raw.status(), raw.reviewStatus(), raw.approvedReviewId(),
                    raw.reconciliationPassed(), raw.supersedesSnapshotId(),
                    raw.creationReason(), raw.populationEvidence(), List.of(),
                    raw.createdBy(), raw.createdAt()
            );
        }
        return raw;
    }

    @Override
    @Transactional(readOnly = true)
    public ReconciliationReportResponse getSnapshotReconciliation(UUID userId, Role role, UUID snapshotId) {
        enforceAccess(userId, role, snapshotId);
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
        return ledgerService.reconcile(snapshot.getCurrency());
    }

    @Override
    @Transactional
    public AuditEvidenceResponse attachEvidence(UUID userId, Role role, UUID snapshotId, AttachEvidenceRequest request) {
        enforceAccess(userId, role, snapshotId);
        snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        String ref = request.evidenceReference().trim();
        String summary = request.summary().trim();
        String digest = computeDigest(request.evidenceType(), ref, summary);

        AuditEvidence saved = evidenceRepository.save(new AuditEvidence(
                UUID.randomUUID(),
                snapshotId,
                null,
                request.evidenceType(),
                ref,
                digest,
                summary,
                userId
        ));

        auditService.recordEvent(
                userId,
                "AUDIT_EVIDENCE_ATTACHED",
                "SNAPSHOT",
                snapshotId,
                saved.getId().toString(),
                Map.of(
                        "evidenceId", saved.getId().toString(),
                        "evidenceType", request.evidenceType().name(),
                        "evidenceReference", ref,
                        "contentDigest", digest
                )
        );

        return AuditEvidenceResponse.from(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEvidenceResponse> getSnapshotEvidence(UUID userId, Role role, UUID snapshotId) {
        enforceAccess(userId, role, snapshotId);
        return evidenceRepository.findAllBySnapshotIdOrderByCreatedAtAsc(snapshotId).stream()
                .map(AuditEvidenceResponse::from)
                .toList();
    }

    @Override
    @Transactional
    public AuditReviewResponse submitReview(UUID auditorId, UUID snapshotId, SubmitAuditReviewRequest request) {
        AuditorAssignment assignment = assignmentRepository.findByAuditorIdAndSnapshotId(auditorId, snapshotId)
                .orElseThrow(() -> new BusinessException(
                        "Auditor is not assigned to snapshot " + snapshotId,
                        HttpStatus.FORBIDDEN
                ));

        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        if (snapshot.getReviewStatus() != SnapshotReviewStatus.UNDER_EXTERNAL_REVIEW) {
            throw new BusinessException(
                    "Snapshot must be UNDER_EXTERNAL_REVIEW to submit a review (current: "
                            + snapshot.getReviewStatus() + ")",
                    HttpStatus.CONFLICT
            );
        }

        if (request.decision() == ReviewDecision.APPROVED) {
            boolean hasRegistry = evidenceRepository.existsBySnapshotIdAndEvidenceType(
                    snapshotId, EvidenceType.ACCOUNT_REGISTRY_COMPARISON);
            boolean hasWatermark = evidenceRepository.existsBySnapshotIdAndEvidenceType(
                    snapshotId, EvidenceType.POPULATION_WATERMARK_PROOF);
            if (!hasRegistry || !hasWatermark) {
                throw new BusinessException(
                        "Cannot approve snapshot without baseline registry comparison and watermark evidence",
                        HttpStatus.UNPROCESSABLE_ENTITY
                );
            }
        }

        AuditReview review = reviewRepository.save(new AuditReview(
                UUID.randomUUID(),
                assignment.getId(),
                snapshotId,
                auditorId,
                request.decision(),
                request.findings().trim()
        ));

        assignment.markCompleted();
        assignmentRepository.save(assignment);

        boolean approved = request.decision() == ReviewDecision.APPROVED;
        snapshot.recordAuditDecision(approved, review.getId());
        snapshotRepository.save(snapshot);

        Map<String, Object> meta = Map.of(
                "reviewId", review.getId().toString(),
                "snapshotId", snapshotId.toString(),
                "auditorId", auditorId.toString(),
                "decision", request.decision().name(),
                "reviewStatus", snapshot.getReviewStatus().name()
        );
        auditService.recordEvent(
                auditorId,
                "AUDITOR_REVIEW_RECORDED",
                "SNAPSHOT",
                snapshotId,
                review.getId().toString(),
                meta
        );
        outboxService.enqueue(
                "SNAPSHOT",
                snapshotId,
                approved ? "SNAPSHOT_APPROVED" : "SNAPSHOT_REJECTED",
                KafkaTopics.SNAPSHOT_EVENTS,
                snapshotId.toString(),
                null,
                snapshot.getTotalLiabilitiesMinor(),
                snapshot.getCurrency(),
                meta
        );
        metrics.recordAuditReviewDuration(
                Duration.between(assignment.getAssignedAt(), Instant.now()),
                request.decision().name()
        );
        cacheInvalidator.evictAuditorDashboardAfterCommit(auditorId);

        return AuditReviewResponse.from(review, snapshot.getReviewStatus());
    }

    @Override
    @Transactional
    public SnapshotResponse promoteToEligibleForProof(UUID actorUserId, Role actorRole, UUID snapshotId) {
        enforceAccess(actorUserId, actorRole, snapshotId);
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        if (snapshot.getReviewStatus() != SnapshotReviewStatus.APPROVED) {
            throw new BusinessException(
                    "Only APPROVED snapshots can be marked ELIGIBLE_FOR_PROOF (current: "
                            + snapshot.getReviewStatus() + ")",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }

        snapshot.markEligibleForProof();
        snapshotRepository.save(snapshot);

        Map<String, Object> meta = Map.of(
                "snapshotId", snapshotId.toString(),
                "reviewStatus", snapshot.getReviewStatus().name(),
                "approvedReviewId", snapshot.getApprovedReviewId() != null ? snapshot.getApprovedReviewId().toString() : "NONE"
        );
        auditService.recordEvent(
                actorUserId,
                "SNAPSHOT_ELIGIBLE_FOR_PROOF",
                "SNAPSHOT",
                snapshotId,
                snapshotId.toString(),
                meta
        );
        outboxService.enqueue(
                "SNAPSHOT",
                snapshotId,
                "SNAPSHOT_ELIGIBLE_FOR_PROOF",
                KafkaTopics.SNAPSHOT_EVENTS,
                snapshotId.toString(),
                null,
                snapshot.getTotalLiabilitiesMinor(),
                snapshot.getCurrency(),
                meta
        );
        assignmentRepository.findAllBySnapshotIdOrderByAssignedAtDesc(snapshotId)
                .forEach(a -> cacheInvalidator.evictAuditorDashboardAfterCommit(a.getAuditorId()));
        cacheInvalidator.evictAdminDashboardAfterCommit();

        return snapshotService.getSnapshotById(snapshotId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void attachBaselineCompletenessEvidence(UUID actorUserId, SnapshotResponse snapshot) {
        var ev = snapshot.populationEvidence();
        saveBaselineEvidence(
                snapshot.id(),
                EvidenceType.ACCOUNT_REGISTRY_COMPARISON,
                "registry-check:" + snapshot.id(),
                "Registry accounts=" + ev.registryTotalAccounts()
                        + ", included=" + ev.includedAccountsCount()
                        + ", missingMappings=" + ev.missingLedgerMappingAccountIds().size()
                        + ", duplicates=" + ev.duplicateAccountIds().size(),
                actorUserId
        );
        saveBaselineEvidence(
                snapshot.id(),
                EvidenceType.LEDGER_TRANSACTION_RECONCILIATION,
                "ledger-recon:" + snapshot.id(),
                "debitsEqualCredits=" + ev.debitsEqualCreditsAtWatermark()
                        + ", liabilitiesMatchLedger=" + ev.liabilitiesMatchLedgerAtWatermark()
                        + ", totalLiabilitiesMinor=" + snapshot.totalLiabilitiesMinor(),
                actorUserId
        );
        saveBaselineEvidence(
                snapshot.id(),
                EvidenceType.POPULATION_WATERMARK_PROOF,
                "watermark:" + snapshot.ledgerWatermark(),
                "currency=" + snapshot.currency()
                        + ", ledgerWatermark=" + snapshot.ledgerWatermark()
                        + ", zeroNonCompleted=" + ev.zeroNonCompletedEntriesAtWatermark(),
                actorUserId
        );
    }

    private void saveBaselineEvidence(
            UUID snapshotId,
            EvidenceType type,
            String ref,
            String summary,
            UUID submittedBy) {
        evidenceRepository.save(new AuditEvidence(
                UUID.randomUUID(),
                snapshotId,
                null,
                type,
                ref,
                computeDigest(type, ref, summary),
                summary,
                submittedBy
        ));
    }

    private void enforceAccess(UUID userId, Role role, UUID snapshotId) {
        if (role == Role.ADMIN) {
            return;
        }
        if (role == Role.AUDITOR && assignmentRepository.existsByAuditorIdAndSnapshotId(userId, snapshotId)) {
            return;
        }
        throw new BusinessException("You are not authorized to access this audit snapshot", HttpStatus.FORBIDDEN);
    }

    private static String computeDigest(EvidenceType type, String reference, String summary) {
        String canonical = type.name() + "|" + reference + "|" + summary;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
