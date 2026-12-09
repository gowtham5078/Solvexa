package com.veriledger.merkle.repository;

import com.veriledger.merkle.entity.MerkleNode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerkleNodeRepository extends JpaRepository<MerkleNode, UUID> {

    List<MerkleNode> findAllByTreeIdOrderByNodeLevelAscNodeIndexAsc(UUID treeId);

    Optional<MerkleNode> findByTreeIdAndNodeLevelAndNodeIndex(UUID treeId, int nodeLevel, int nodeIndex);
}
