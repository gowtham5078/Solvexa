package com.veriledger.audit.service;

import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.dto.AuditEventResponse;
import com.veriledger.audit.entity.AuditChainHead;
import com.veriledger.audit.entity.AuditEvent;
import com.veriledger.audit.repository.AuditChainHeadRepository;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.common.response.PagedResponse;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuditServiceImpl implements AuditService {

    public static final String GENESIS_HASH = "0".repeat(64);
    private static final Logger log = LoggerFactory.getLogger(AuditServiceImpl.class);
    private static final HexFormat HEX = HexFormat.of();

    private final AuditEventRepository auditEventRepository;
    private final AuditChainHeadRepository auditChainHeadRepository;
    private final OutboxService outboxService;

    public AuditServiceImpl(
            AuditEventRepository auditEventRepository,
            AuditChainHeadRepository auditChainHeadRepository,
            OutboxService outboxService) {
        this.auditEventRepository = auditEventRepository;
        this.auditChainHeadRepository = auditChainHeadRepository;
        this.outboxService = outboxService;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public AuditEventResponse recordEvent(
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String correlationId,
            Map<String, ?> payload) {
        return appendChainedEvent(actorId, action, entityType, entityId, correlationId, payload);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditEventResponse recordEventInNewTransaction(
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String correlationId,
            Map<String, ?> payload) {
        return appendChainedEvent(actorId, action, entityType, entityId, correlationId, payload);
    }

    private static final int VERIFY_BATCH_SIZE = 500;

    @Override
    @Transactional(readOnly = true)
    public AuditChainVerificationResponse verifyHashChain() {
        return verifyHashChainFromCheckpoint(0L, GENESIS_HASH);
    }

    @Override
    @Transactional(readOnly = true)
    public AuditChainVerificationResponse verifyHashChainFromCheckpoint(long checkpointSequence, String checkpointHash) {
        AuditChainHead head = auditChainHeadRepository.findById(1)
                .orElseThrow(() -> new IllegalStateException("Audit chain head is missing"));

        long safeStartSeq = Math.max(0L, checkpointSequence);
        String anchorHash = (checkpointHash == null || checkpointHash.isBlank()) ? GENESIS_HASH : checkpointHash;
        long expectedSequence = safeStartSeq + 1L;
        String expectedPreviousHash = anchorHash;
        long checked = 0L;
        int pageNum = 0;

        Page<AuditEvent> slice;
        do {
            Pageable pageable = PageRequest.of(pageNum++, VERIFY_BATCH_SIZE);
            slice = safeStartSeq == 0L
                    ? auditEventRepository.findAllByOrderBySequenceNumberAsc(pageable)
                    : auditEventRepository.findAllBySequenceNumberGreaterThanOrderBySequenceNumberAsc(safeStartSeq, pageable);

            if (pageNum == 1 && slice.isEmpty()) {
                if (head.getLatestSequence() != safeStartSeq || !anchorHash.equals(head.getLatestHash())) {
                    return AuditChainVerificationResponse.broken(
                            0, head.getLatestSequence(), head.getLatestHash(), expectedSequence,
                            "No audit events found past sequence " + safeStartSeq + " while chain head indicates sequence " + head.getLatestSequence()
                    );
                }
                return AuditChainVerificationResponse.ok(0, safeStartSeq, anchorHash);
            }

            for (AuditEvent event : slice.getContent()) {
                checked++;
                if (event.getSequenceNumber() != expectedSequence) {
                    return AuditChainVerificationResponse.broken(
                            checked, head.getLatestSequence(), head.getLatestHash(), expectedSequence,
                            "Sequence gap or reordering detected: expected " + expectedSequence
                                    + " but found " + event.getSequenceNumber()
                    );
                }
                if (!expectedPreviousHash.equals(event.getPreviousHash())) {
                    return AuditChainVerificationResponse.broken(
                            checked, head.getLatestSequence(), head.getLatestHash(), event.getSequenceNumber(),
                            "Previous hash mismatch at sequence " + event.getSequenceNumber()
                    );
                }
                String recomputed = computeEventHash(
                        event.getId(),
                        event.getSequenceNumber(),
                        event.getActorId(),
                        event.getAction(),
                        event.getEntityType(),
                        event.getEntityId(),
                        event.getEventPayload(),
                        event.getOccurredAt(),
                        event.getCorrelationId(),
                        event.getPreviousHash()
                );
                if (!recomputed.equals(event.getEventHash())) {
                    return AuditChainVerificationResponse.broken(
                            checked, head.getLatestSequence(), head.getLatestHash(), event.getSequenceNumber(),
                            "Event hash mismatch (tampered payload or metadata) at sequence " + event.getSequenceNumber()
                    );
                }
                expectedPreviousHash = event.getEventHash();
                expectedSequence++;
            }
        } while (slice.hasNext());

        long lastSeq = expectedSequence - 1L;
        if (head.getLatestSequence() != lastSeq || !expectedPreviousHash.equals(head.getLatestHash())) {
            return AuditChainVerificationResponse.broken(
                    checked, head.getLatestSequence(), head.getLatestHash(), lastSeq,
                    "Chain head does not match last recorded audit event"
            );
        }

        return AuditChainVerificationResponse.ok(checked, lastSeq, expectedPreviousHash);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEventResponse> getAllAuditEvents() {
        return auditEventRepository.findAllByOrderBySequenceNumberDesc()
                .stream()
                .map(AuditEventResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<AuditEventResponse> getAuditEventsPaged(Pageable pageable) {
        return PagedResponse.from(auditEventRepository.findAllByOrderBySequenceNumberDesc(pageable)
                .map(AuditEventResponse::from));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEventResponse> getEntityAuditEvents(String entityType, UUID entityId) {
        return auditEventRepository.findAllByEntityTypeAndEntityIdOrderBySequenceNumberAsc(entityType, entityId)
                .stream()
                .map(AuditEventResponse::from)
                .toList();
    }

    private AuditEventResponse appendChainedEvent(
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String correlationId,
            Map<String, ?> payload) {
        AuditChainHead head = auditChainHeadRepository.findSingletonForUpdate()
                .orElseThrow(() -> new IllegalStateException("Audit chain head singleton missing"));

        UUID eventId = UUID.randomUUID();
        long nextSequence = head.getLatestSequence() + 1L;
        String previousHash = head.getLatestHash();
        // Truncate to milliseconds for identical round-trip across H2 and PostgreSQL TIMESTAMP WITH TIME ZONE
        Instant occurredAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        String resolvedCorrelationId = (correlationId == null || correlationId.isBlank())
                ? eventId.toString()
                : correlationId.trim();
        String serializedPayload = serializeCanonicalPayload(payload);

        String eventHash = computeEventHash(
                eventId,
                nextSequence,
                actorId,
                action,
                entityType,
                entityId,
                serializedPayload,
                occurredAt,
                resolvedCorrelationId,
                previousHash
        );

        AuditEvent saved = auditEventRepository.save(new AuditEvent(
                eventId,
                nextSequence,
                actorId,
                action,
                entityType,
                entityId,
                serializedPayload,
                occurredAt,
                resolvedCorrelationId,
                previousHash,
                eventHash
        ));
        head.advance(nextSequence, eventHash);
        auditChainHeadRepository.save(head);

        outboxService.enqueue(
                "AUDIT_EVENT",
                saved.getId(),
                action,
                KafkaTopics.AUDIT_EVENTS,
                saved.getId().toString(),
                null,
                null,
                null,
                Map.of(
                        "sequenceNumber", nextSequence,
                        "entityType", entityType,
                        "entityId", entityId != null ? entityId.toString() : "NONE",
                        "eventHash", eventHash
                )
        );

        log.debug("Appended audit event seq={} action={} entityType={} entityId={}",
                nextSequence, action, entityType, entityId);
        return AuditEventResponse.from(saved);
    }

    public static String serializeCanonicalPayload(Map<String, ?> payload) {
        if (payload == null || payload.isEmpty()) {
            return "{}";
        }
        TreeMap<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, ?> entry : payload.entrySet()) {
            if (entry.getKey() != null) {
                sorted.put(entry.getKey(), entry.getValue() != null ? String.valueOf(entry.getValue()) : "null");
            }
        }
        return sorted.entrySet().stream()
                .map(e -> escapeJson(e.getKey()) + ":" + escapeJson(e.getValue()))
                .collect(Collectors.joining(",", "{", "}"));
    }

    public static String computeEventHash(
            UUID id,
            long sequenceNumber,
            UUID actorId,
            String action,
            String entityType,
            UUID entityId,
            String eventPayload,
            Instant occurredAt,
            String correlationId,
            String previousHash) {
        String canonical = String.join("|",
                String.valueOf(sequenceNumber),
                id.toString(),
                actorId != null ? actorId.toString() : "SYSTEM",
                action,
                entityType,
                entityId != null ? entityId.toString() : "NONE",
                String.valueOf(occurredAt.truncatedTo(ChronoUnit.MILLIS).toEpochMilli()),
                correlationId,
                eventPayload,
                previousHash
        );
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    private static String escapeJson(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
