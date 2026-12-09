package com.veriledger.proof.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.proof.dto.ProofJobStatusResponse;
import com.veriledger.proof.service.ZkProofJobCoordinator;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/proofs")
public class ZkProofJobController {

    private final ZkProofJobCoordinator jobCoordinator;

    public ZkProofJobController(ZkProofJobCoordinator jobCoordinator) {
        this.jobCoordinator = jobCoordinator;
    }

    @PostMapping("/snapshots/{snapshotId}/generate-async")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<ProofJobStatusResponse>> generateProofAsync(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProofJobStatusResponse job = jobCoordinator.submitAsyncProofGeneration(principal.getId(), snapshotId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok("ZK proof generation queued", job));
    }

    @GetMapping("/jobs/{jobId}/status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ProofJobStatusResponse>> getJobStatus(
            @PathVariable UUID jobId,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProofJobStatusResponse status = jobCoordinator.getJobStatus(jobId, principal);
        return ResponseEntity.ok(ApiResponse.ok(status));
    }
}
