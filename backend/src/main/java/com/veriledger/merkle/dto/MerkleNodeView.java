package com.veriledger.merkle.dto;

import java.util.UUID;

public record MerkleNodeView(
        UUID id,
        int level,
        int index,
        String nodeHash,
        Long nodeSumMinor,
        UUID leftChildId,
        UUID rightChildId,
        boolean sumRedacted,
        Boolean emptyLeaf
) {
}
