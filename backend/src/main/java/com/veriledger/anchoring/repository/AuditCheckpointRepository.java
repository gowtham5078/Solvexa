package com.veriledger.anchoring.repository;

import com.veriledger.anchoring.entity.AuditCheckpoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuditCheckpointRepository extends JpaRepository<AuditCheckpoint, UUID> {

    List<AuditCheckpoint> findAllByOrderByAnchoredAtDesc();

    Optional<AuditCheckpoint> findByCheckpointCode(String checkpointCode);
}
