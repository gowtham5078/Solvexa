package com.veriledger.attestation.controller;

import com.veriledger.attestation.dto.BankAttestationResponse;
import com.veriledger.attestation.dto.BankTrustedKeyResponse;
import com.veriledger.attestation.dto.RegisterBankKeyRequest;
import com.veriledger.attestation.dto.RotateBankKeyRequest;
import com.veriledger.attestation.dto.SubmitBankAttestationRequest;
import com.veriledger.attestation.service.BankAttestationService;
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
@RequestMapping("/api/v1/attestations")
@PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
public class BankAttestationController {

    private final BankAttestationService attestationService;

    public BankAttestationController(BankAttestationService attestationService) {
        this.attestationService = attestationService;
    }

    @PostMapping("/keys")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<BankTrustedKeyResponse>> registerTrustedKey(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody RegisterBankKeyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Trusted bank public key registered",
                        attestationService.registerTrustedKey(principal.getId(), request)));
    }

    @PostMapping("/keys/{keyId}/rotate")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<BankTrustedKeyResponse>> rotateTrustedKey(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String keyId,
            @Valid @RequestBody RotateBankKeyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Trusted bank key rotated",
                        attestationService.rotateTrustedKey(principal.getId(), keyId, request)));
    }

    @PostMapping("/keys/{keyId}/revoke")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<BankTrustedKeyResponse>> revokeTrustedKey(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String keyId,
            @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(ApiResponse.ok("Trusted bank key revoked",
                attestationService.revokeTrustedKey(principal.getId(), keyId, reason)));
    }

    @PostMapping("/keys/{keyId}/compromise")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<BankTrustedKeyResponse>> markKeyCompromised(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String keyId,
            @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(ApiResponse.ok("Trusted bank key marked compromised",
                attestationService.markKeyCompromised(principal.getId(), keyId, reason)));
    }

    @GetMapping("/keys")
    public ResponseEntity<ApiResponse<List<BankTrustedKeyResponse>>> listTrustedKeys() {
        return ResponseEntity.ok(ApiResponse.ok(attestationService.listTrustedKeys()));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<BankAttestationResponse>> submitAttestation(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody SubmitBankAttestationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Bank asset attestation verified and accepted",
                        attestationService.submitAndVerifyAttestation(principal.getId(), request)));
    }

    @PostMapping("/{attestationId}/revoke")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<BankAttestationResponse>> revokeAttestation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID attestationId,
            @RequestParam(required = false) String reason) {
        return ResponseEntity.ok(ApiResponse.ok("Bank attestation revoked",
                attestationService.revokeAttestation(principal.getId(), attestationId, reason)));
    }

    @GetMapping("/snapshot/{snapshotId}")
    public ResponseEntity<ApiResponse<List<BankAttestationResponse>>> listSnapshotAttestations(
            @PathVariable UUID snapshotId) {
        return ResponseEntity.ok(ApiResponse.ok(attestationService.listSnapshotAttestations(snapshotId)));
    }

    @GetMapping("/snapshot/{snapshotId}/active")
    public ResponseEntity<ApiResponse<BankAttestationResponse>> getActiveAttestation(
            @PathVariable UUID snapshotId) {
        return ResponseEntity.ok(ApiResponse.ok(attestationService.getActiveAttestationForSnapshot(snapshotId)));
    }
}
