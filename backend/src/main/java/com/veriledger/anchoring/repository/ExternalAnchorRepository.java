package com.veriledger.anchoring.repository;

import com.veriledger.anchoring.entity.ExternalAnchor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExternalAnchorRepository extends JpaRepository<ExternalAnchor, UUID> {

    Optional<ExternalAnchor> findBySnapshotIdAndAnchorType(UUID snapshotId, String anchorType);

    List<ExternalAnchor> findAllBySnapshotIdOrderByAnchoredAtDesc(UUID snapshotId);

    List<ExternalAnchor> findAllByOrderByAnchoredAtDesc();
}
