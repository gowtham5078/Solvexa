package com.veriledger.auditor.controller;

import com.veriledger.auditor.dto.AssignAuditorRequest;
import com.veriledger.auditor.dto.AttachEvidenceRequest;
import com.veriledger.auditor.dto.AuditEvidenceResponse;
import com.veriledger.auditor.dto.AuditReviewResponse;
import com.veriledger.auditor.dto.AuditorAssignmentResponse;
import com.veriledger.auditor.dto.SubmitAuditReviewRequest;
import com.veriledger.auditor.service.AuditorWorkflowService;
import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.ledger.dto.ReconciliationReportResponse;
import com.veriledger.snapshot.dto.SnapshotResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auditor")
public class AuditorController {

    private final AuditorWorkflowService auditorWorkflowService;

    public AuditorController(AuditorWorkflowService auditorWorkflowService) {
        this.auditorWorkflowService = auditorWorkflowService;
    }

    @GetMapping("/auditors")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<List<UserResponse>>> listAvailableAuditors() {
        return ResponseEntity.ok(ApiResponse.ok(auditorWorkflowService.listAvailableAuditors()));
    }

    @PostMapping("/assignments")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<AuditorAssignmentResponse>> assignAuditor(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AssignAuditorRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Auditor assigned to snapshot",
                        auditorWorkflowService.assignAuditor(principal.getId(), request)));
    }

    @GetMapping("/assignments/me")
    @PreAuthorize("hasRole('AUDITOR')")
    public ResponseEntity<ApiResponse<List<AuditorAssignmentResponse>>> getMyAssignments(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                auditorWorkflowService.getAssignmentsForAuditor(principal.getId())
        ));
    }

    @GetMapping("/snapshots/{snapshotId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<SnapshotResponse>> getAssignedSnapshot(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                auditorWorkflowService.getAssignedSnapshot(principal.getId(), principal.getRole(), snapshotId)
        ));
    }

    @GetMapping("/snapshots/{snapshotId}/reconciliation")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<ReconciliationReportResponse>> getSnapshotReconciliation(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                auditorWorkflowService.getSnapshotReconciliation(principal.getId(), principal.getRole(), snapshotId)
        ));
    }

    @GetMapping("/snapshots/{snapshotId}/evidence")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<List<AuditEvidenceResponse>>> getSnapshotEvidence(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                auditorWorkflowService.getSnapshotEvidence(principal.getId(), principal.getRole(), snapshotId)
        ));
    }

    @PostMapping("/snapshots/{snapshotId}/evidence")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<AuditEvidenceResponse>> attachEvidence(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AttachEvidenceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Completeness evidence attached",
                        auditorWorkflowService.attachEvidence(
                                principal.getId(), principal.getRole(), snapshotId, request)));
    }

    @PostMapping("/snapshots/{snapshotId}/review")
    @PreAuthorize("hasRole('AUDITOR')")
    public ResponseEntity<ApiResponse<AuditReviewResponse>> submitReview(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody SubmitAuditReviewRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Auditor review recorded",
                        auditorWorkflowService.submitReview(principal.getId(), snapshotId, request)));
    }

    @PostMapping("/snapshots/{snapshotId}/eligible-for-proof")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<SnapshotResponse>> promoteToEligibleForProof(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Snapshot promoted to ELIGIBLE_FOR_PROOF",
                auditorWorkflowService.promoteToEligibleForProof(principal.getId(), principal.getRole(), snapshotId)
        ));
    }
}
