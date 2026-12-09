package com.veriledger.merkle.dto;

import java.util.List;
import java.util.UUID;

public record MerkleInclusionProofResponse(
        UUID snapshotId,
        UUID treeId,
        UUID accountId,
        int leafIndex,
        long balanceMinor,
        String saltHex,
        String leafHash,
        String rootHash,
        long rootSumMinor,
        int treeDepth,
        String hashAlgorithm,
        List<MerkleProofStep> siblings
) {
}
