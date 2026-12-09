package com.veriledger.merkle.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.merkle.dto.AnchorComparisonResponse;
import com.veriledger.merkle.dto.MerkleInclusionProofResponse;
import com.veriledger.merkle.dto.MerkleTreeResponse;
import com.veriledger.merkle.dto.MerkleTreeStructureResponse;
import com.veriledger.merkle.dto.ProofVerificationResult;
import com.veriledger.merkle.service.MerkleSumTreeService;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merkle")
public class MerkleTreeController {

    private final MerkleSumTreeService merkleService;

    public MerkleTreeController(MerkleSumTreeService merkleService) {
        this.merkleService = merkleService;
    }

    @PostMapping("/snapshots/{snapshotId}/build")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<MerkleTreeResponse>> buildTree(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Poseidon Merkle Sum Tree built",
                        merkleService.buildTreeForSnapshot(principal.getId(), snapshotId)));
    }

    @GetMapping("/snapshots/{snapshotId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<MerkleTreeResponse>> getTree(@PathVariable UUID snapshotId) {
        return ResponseEntity.ok(ApiResponse.ok(merkleService.getTreeForSnapshot(snapshotId)));
    }

    @GetMapping("/snapshots/{snapshotId}/nodes")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<MerkleTreeStructureResponse>> getTreeStructure(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                merkleService.getTreeStructure(snapshotId, principal.getId(), principal.getRole())
        ));
    }

    @GetMapping("/snapshots/{snapshotId}/accounts/{accountId}/proof")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    public ResponseEntity<ApiResponse<MerkleInclusionProofResponse>> getInclusionProof(
            @PathVariable UUID snapshotId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                merkleService.getCustomerInclusionProof(
                        snapshotId, accountId, principal.getId(), principal.getRole()
                )
        ));
    }

    @PostMapping("/verify-proof")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ProofVerificationResult>> verifyInclusionProof(
            @RequestBody MerkleInclusionProofResponse proof) {
        ProofVerificationResult result = merkleService.verifyInclusionProof(proof);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }

    @PostMapping("/snapshots/{snapshotId}/compare-anchor")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<AnchorComparisonResponse>> compareWithAnchor(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AnchorComparisonResponse result = merkleService.compareWithExternalAnchor(principal.getId(), snapshotId);
        HttpStatus status = result.valid() ? HttpStatus.OK : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(ApiResponse.ok(result.message(), result));
    }
}
