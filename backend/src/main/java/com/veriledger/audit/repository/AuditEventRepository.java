package com.veriledger.audit.repository;

import com.veriledger.audit.entity.AuditEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

    Optional<AuditEvent> findBySequenceNumber(long sequenceNumber);

    List<AuditEvent> findAllByOrderBySequenceNumberAsc();

    Page<AuditEvent> findAllByOrderBySequenceNumberAsc(Pageable pageable);

    Page<AuditEvent> findAllBySequenceNumberGreaterThanOrderBySequenceNumberAsc(long sequenceNumber, Pageable pageable);

    List<AuditEvent> findAllByOrderBySequenceNumberDesc();

    Page<AuditEvent> findAllByOrderBySequenceNumberDesc(Pageable pageable);

    List<AuditEvent> findAllByEntityTypeAndEntityIdOrderBySequenceNumberAsc(String entityType, UUID entityId);

    List<AuditEvent> findAllByCorrelationIdOrderBySequenceNumberAsc(String correlationId);
}
