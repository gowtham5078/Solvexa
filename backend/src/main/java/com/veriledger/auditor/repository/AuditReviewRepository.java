package com.veriledger.auditor.repository;

import com.veriledger.auditor.entity.AuditReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuditReviewRepository extends JpaRepository<AuditReview, UUID> {

    Optional<AuditReview> findByAssignmentId(UUID assignmentId);

    List<AuditReview> findAllBySnapshotIdOrderByReviewedAtDesc(UUID snapshotId);
}
