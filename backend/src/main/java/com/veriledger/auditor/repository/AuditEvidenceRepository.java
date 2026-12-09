package com.veriledger.auditor.repository;

import com.veriledger.auditor.entity.AuditEvidence;
import com.veriledger.auditor.entity.EvidenceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AuditEvidenceRepository extends JpaRepository<AuditEvidence, UUID> {

    List<AuditEvidence> findAllBySnapshotIdOrderByCreatedAtAsc(UUID snapshotId);

    boolean existsBySnapshotIdAndEvidenceType(UUID snapshotId, EvidenceType evidenceType);
}
