package com.veriledger.anchoring.controller;

import com.veriledger.anchoring.dto.AnchorMerkleRootRequest;
import com.veriledger.anchoring.dto.AnchorVerificationResponse;
import com.veriledger.anchoring.dto.AuditCheckpointResponse;
import com.veriledger.anchoring.dto.ExternalAnchorResponse;
import com.veriledger.anchoring.service.AnchoringService;
import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.security.UserPrincipal;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/anchors")
@PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
public class AnchoringController {

    private final AnchoringService anchoringService;

    public AnchoringController(AnchoringService anchoringService) {
        this.anchoringService = anchoringService;
    }

    @PostMapping("/audit-checkpoints")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<AuditCheckpointResponse>> anchorAuditCheckpoint(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Audit checkpoint anchored externally",
                        anchoringService.anchorLatestAuditCheckpoint(principal.getId())));
    }

    @GetMapping("/audit-checkpoints")
    public ResponseEntity<ApiResponse<List<AuditCheckpointResponse>>> listAuditCheckpoints() {
        return ResponseEntity.ok(ApiResponse.ok(anchoringService.listAuditCheckpoints()));
    }

    @GetMapping("/audit-checkpoints/{checkpointId}/verify")
    public ResponseEntity<ApiResponse<AnchorVerificationResponse>> verifyAuditCheckpoint(
            @PathVariable UUID checkpointId) {
        AnchorVerificationResponse result = anchoringService.checkAuditCheckpoint(checkpointId);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }

    @PostMapping("/audit-checkpoints/{checkpointId}/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<AnchorVerificationResponse>> persistVerifyAuditCheckpoint(
            @PathVariable UUID checkpointId) {
        AnchorVerificationResponse result = anchoringService.verifyAuditCheckpoint(checkpointId);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }

    @PostMapping("/merkle-roots")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<ExternalAnchorResponse>> anchorMerkleRoot(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AnchorMerkleRootRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Merkle root anchored externally",
                        anchoringService.anchorSnapshotMerkleRoot(principal.getId(), request)));
    }

    @GetMapping("/merkle-roots")
    public ResponseEntity<ApiResponse<List<ExternalAnchorResponse>>> listExternalAnchors() {
        return ResponseEntity.ok(ApiResponse.ok(anchoringService.listExternalAnchors()));
    }

    @GetMapping("/merkle-roots/{snapshotId}/verify")
    public ResponseEntity<ApiResponse<AnchorVerificationResponse>> verifyMerkleAnchor(
            @PathVariable UUID snapshotId,
            @RequestParam(required = false) String candidateMerkleRoot) {
        AnchorVerificationResponse result = anchoringService.checkSnapshotMerkleAnchor(snapshotId, candidateMerkleRoot);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }

    @PostMapping("/merkle-roots/{snapshotId}/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<AnchorVerificationResponse>> persistVerifyMerkleAnchor(
            @PathVariable UUID snapshotId,
            @RequestParam(required = false) String candidateMerkleRoot) {
        AnchorVerificationResponse result = anchoringService.verifySnapshotMerkleAnchor(snapshotId, candidateMerkleRoot);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }
}
