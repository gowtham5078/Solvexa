package com.veriledger.merkle.repository;

import com.veriledger.merkle.entity.MerkleTree;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MerkleTreeRepository extends JpaRepository<MerkleTree, UUID> {

    Optional<MerkleTree> findBySnapshotId(UUID snapshotId);

    boolean existsBySnapshotId(UUID snapshotId);
}
