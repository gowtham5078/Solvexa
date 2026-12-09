package com.veriledger.merkle.dto;

import java.util.List;

public record MerkleTreeStructureResponse(
        MerkleTreeResponse tree,
        boolean leafSumsRedacted,
        List<MerkleNodeView> nodes
) {
}
