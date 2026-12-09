package com.veriledger.auditor.service;

import com.veriledger.auditor.dto.AssignAuditorRequest;
import com.veriledger.auditor.dto.AttachEvidenceRequest;
import com.veriledger.auditor.dto.AuditEvidenceResponse;
import com.veriledger.auditor.dto.AuditReviewResponse;
import com.veriledger.auditor.dto.AuditorAssignmentResponse;
import com.veriledger.auditor.dto.SubmitAuditReviewRequest;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.snapshot.dto.SnapshotResponse;

import java.util.List;
import java.util.UUID;

public interface AuditorWorkflowService {

    AuditorAssignmentResponse assignAuditor(UUID adminUserId, AssignAuditorRequest request);

    List<AuditorAssignmentResponse> getAssignmentsForAuditor(UUID auditorId);

    SnapshotResponse getAssignedSnapshot(UUID userId, Role role, UUID snapshotId);

    ReconciliationReportResponse getSnapshotReconciliation(UUID userId, Role role, UUID snapshotId);

    AuditEvidenceResponse attachEvidence(UUID userId, Role role, UUID snapshotId, AttachEvidenceRequest request);

    List<AuditEvidenceResponse> getSnapshotEvidence(UUID userId, Role role, UUID snapshotId);

    AuditReviewResponse submitReview(UUID auditorId, UUID snapshotId, SubmitAuditReviewRequest request);

    SnapshotResponse promoteToEligibleForProof(UUID actorUserId, Role actorRole, UUID snapshotId);

    void attachBaselineCompletenessEvidence(UUID actorUserId, SnapshotResponse snapshot);

    List<UserResponse> listAvailableAuditors();
}
