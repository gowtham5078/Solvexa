package com.veriledger.merkle.service;

import com.veriledger.identity.entity.Role;
import com.veriledger.merkle.dto.AnchorComparisonResponse;
import com.veriledger.merkle.dto.MerkleInclusionProofResponse;
import com.veriledger.merkle.dto.MerkleTreeResponse;
import com.veriledger.merkle.dto.MerkleTreeStructureResponse;
import com.veriledger.merkle.dto.ProofVerificationResult;

import java.util.UUID;

public interface MerkleSumTreeService {

    MerkleTreeResponse buildTreeForSnapshot(UUID actorUserId, UUID snapshotId);

    MerkleTreeResponse getTreeForSnapshot(UUID snapshotId);

    MerkleInclusionProofResponse getCustomerInclusionProof(
            UUID snapshotId,
            UUID accountId,
            UUID requesterId,
            Role requesterRole
    );

    ProofVerificationResult verifyInclusionProof(MerkleInclusionProofResponse proof);

    AnchorComparisonResponse compareWithExternalAnchor(UUID actorUserId, UUID snapshotId);

    MerkleTreeStructureResponse getTreeStructure(UUID snapshotId, UUID requesterId, Role requesterRole);
}
