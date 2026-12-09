package com.veriledger.audit.service;

import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.dto.AuditEventResponse;
import com.veriledger.common.response.PagedResponse;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface AuditService {

    AuditEventResponse recordEvent(
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String correlationId,
            Map<String, ?> payload
    );

    AuditEventResponse recordEventInNewTransaction(
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String correlationId,
            Map<String, ?> payload
    );

    AuditChainVerificationResponse verifyHashChain();

    AuditChainVerificationResponse verifyHashChainFromCheckpoint(long checkpointSequence, String checkpointHash);

    List<AuditEventResponse> getAllAuditEvents();

    PagedResponse<AuditEventResponse> getAuditEventsPaged(Pageable pageable);

    List<AuditEventResponse> getEntityAuditEvents(String entityType, UUID entityId);
}
