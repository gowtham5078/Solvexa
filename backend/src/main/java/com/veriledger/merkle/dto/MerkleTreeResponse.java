package com.veriledger.merkle.dto;

import com.veriledger.merkle.entity.MerkleTree;

import java.time.Instant;
import java.util.UUID;

public record MerkleTreeResponse(
        UUID id,
        UUID snapshotId,
        String rootHash,
        long rootSumMinor,
        int leafCount,
        int customerCount,
        int treeDepth,
        String hashAlgorithm,
        Boolean anchorMatch,
        UUID createdBy,
        Instant createdAt
) {
    public static MerkleTreeResponse from(MerkleTree tree) {
        return new MerkleTreeResponse(
                tree.getId(),
                tree.getSnapshotId(),
                tree.getRootHash(),
                tree.getRootSumMinor(),
                tree.getLeafCount(),
                tree.getCustomerCount(),
                tree.getTreeDepth(),
                tree.getHashAlgorithm(),
                tree.getAnchorMatch(),
                tree.getCreatedBy(),
                tree.getCreatedAt()
        );
    }
}
