package com.veriledger.auditor.repository;

import com.veriledger.auditor.entity.AuditorAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuditorAssignmentRepository extends JpaRepository<AuditorAssignment, UUID> {

    Optional<AuditorAssignment> findByAuditorIdAndSnapshotId(UUID auditorId, UUID snapshotId);

    List<AuditorAssignment> findAllByAuditorIdOrderByAssignedAtDesc(UUID auditorId);

    List<AuditorAssignment> findAllBySnapshotIdOrderByAssignedAtDesc(UUID snapshotId);

    boolean existsByAuditorIdAndSnapshotId(UUID auditorId, UUID snapshotId);
}
