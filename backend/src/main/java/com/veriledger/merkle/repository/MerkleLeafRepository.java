package com.veriledger.merkle.repository;

import com.veriledger.merkle.entity.MerkleLeaf;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MerkleLeafRepository extends JpaRepository<MerkleLeaf, UUID> {

    List<MerkleLeaf> findAllByTreeIdOrderByLeafIndexAsc(UUID treeId);

    Optional<MerkleLeaf> findByTreeIdAndAccountId(UUID treeId, UUID accountId);
}
