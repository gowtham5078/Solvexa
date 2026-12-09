package com.veriledger.audit.controller;

import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.dto.AuditEventResponse;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.response.ApiResponse;
import com.veriledger.common.response.PagedResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/audit")
@PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping("/events")
    public ResponseEntity<ApiResponse<List<AuditEventResponse>>> getAllAuditEvents() {
        return ResponseEntity.ok(ApiResponse.ok(auditService.getAllAuditEvents()));
    }

    @GetMapping("/events/paged")
    public ResponseEntity<ApiResponse<PagedResponse<AuditEventResponse>>> getAuditEventsPaged(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(200, Math.max(1, size));
        return ResponseEntity.ok(ApiResponse.ok(auditService.getAuditEventsPaged(PageRequest.of(safePage, safeSize))));
    }

    @GetMapping("/events/{entityType}/{entityId}")
    public ResponseEntity<ApiResponse<List<AuditEventResponse>>> getEntityAuditEvents(
            @PathVariable String entityType,
            @PathVariable UUID entityId) {
        return ResponseEntity.ok(ApiResponse.ok(auditService.getEntityAuditEvents(entityType, entityId)));
    }

    @GetMapping("/verify")
    public ResponseEntity<ApiResponse<AuditChainVerificationResponse>> verifyHashChain() {
        AuditChainVerificationResponse verification = auditService.verifyHashChain();
        String message = verification.valid() ? "Audit hash chain is valid" : "Audit hash chain verification failed";
        return ResponseEntity.ok(ApiResponse.ok(message, verification));
    }
}
