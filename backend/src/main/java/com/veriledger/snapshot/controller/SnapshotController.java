package com.veriledger.snapshot.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.snapshot.dto.GenerateSnapshotRequest;
import com.veriledger.snapshot.dto.PopulationCompletenessReport;
import com.veriledger.snapshot.dto.SnapshotResponse;
import com.veriledger.snapshot.service.SnapshotService;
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
@RequestMapping("/api/v1/snapshots")
public class SnapshotController {

    private final SnapshotService snapshotService;

    public SnapshotController(SnapshotService snapshotService) {
        this.snapshotService = snapshotService;
    }

    @PostMapping("/generate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<SnapshotResponse>> generateSnapshot(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody(required = false) GenerateSnapshotRequest request) {
        SnapshotResponse response = snapshotService.generateSnapshot(principal.getId(), request);
        HttpStatus status = response.reconciliationPassed() ? HttpStatus.CREATED : HttpStatus.UNPROCESSABLE_ENTITY;
        String message = response.reconciliationPassed()
                ? "Financial snapshot generated and reconciled"
                : "Snapshot failed consistency or population completeness checks";
        return ResponseEntity.status(status).body(ApiResponse.ok(message, response));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<List<SnapshotResponse>>> listSnapshots(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String currency) {
        return ResponseEntity.ok(ApiResponse.ok(
                snapshotService.listSnapshotsForPrincipal(currency, principal.getId(), principal.getRole())));
    }

    @GetMapping("/{snapshotId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<SnapshotResponse>> getSnapshot(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                snapshotService.getSnapshotByIdForPrincipal(snapshotId, principal.getId(), principal.getRole())));
    }

    @GetMapping("/{snapshotId}/completeness")
    @PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
    public ResponseEntity<ApiResponse<PopulationCompletenessReport>> getCompleteness(
            @PathVariable UUID snapshotId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(ApiResponse.ok(
                snapshotService.getPopulationCompletenessForPrincipal(snapshotId, principal.getId(), principal.getRole())));
    }
}
