package com.veriledger.proof.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.proof.dto.CircuitVersionResponse;
import com.veriledger.proof.dto.ProofRecordResponse;
import com.veriledger.proof.dto.ProofVerificationResponse;
import com.veriledger.proof.dto.VerifySubmittedProofRequest;
import com.veriledger.proof.service.ZkProofService;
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
@RequestMapping("/api/v1/proofs")
public class ZkProofController {

    private final ZkProofService zkProofService;

    public ZkProofController(ZkProofService zkProofService) {
        this.zkProofService = zkProofService;
    }

    @PostMapping("/snapshots/{snapshotId}/generate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<ProofRecordResponse>> generateProof(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Zero-knowledge solvency proof generated",
                        zkProofService.generateSolvencyProof(principal.getId(), snapshotId)));
    }

    @GetMapping("/{proofId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ProofRecordResponse>> getProof(@PathVariable UUID proofId) {
        return ResponseEntity.ok(ApiResponse.ok(zkProofService.getProof(proofId)));
    }

    @GetMapping("/snapshots/{snapshotId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ProofRecordResponse>>> listSnapshotProofs(
            @PathVariable UUID snapshotId) {
        return ResponseEntity.ok(ApiResponse.ok(zkProofService.listProofsForSnapshot(snapshotId)));
    }

    @GetMapping("/published")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ProofRecordResponse>>> listPublishedProofs() {
        return ResponseEntity.ok(ApiResponse.ok(zkProofService.listPublishedProofs()));
    }

    @PostMapping("/{proofId}/verify")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ProofVerificationResponse>> verifyStoredProof(
            @PathVariable UUID proofId,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProofVerificationResponse result = zkProofService.verifyProofById(principal.getId(), proofId);
        return ResponseEntity.ok(ApiResponse.ok(result.details(), result));
    }

    @PostMapping("/verify-independent")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ProofVerificationResponse>> verifyIndependentProof(
            @Valid @RequestBody VerifySubmittedProofRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProofVerificationResponse result = zkProofService.verifySubmittedProof(principal.getId(), request);
        return ResponseEntity.ok(ApiResponse.ok(result.details(), result));
    }

    @GetMapping("/circuits")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<CircuitVersionResponse>>> listCircuits() {
        return ResponseEntity.ok(ApiResponse.ok(zkProofService.listCircuitVersions()));
    }

    @GetMapping("/{proofId}/verifications")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<List<ProofVerificationResponse>>> listVerifications(
            @PathVariable UUID proofId) {
        return ResponseEntity.ok(ApiResponse.ok(zkProofService.listVerificationsForProof(proofId)));
    }
}
