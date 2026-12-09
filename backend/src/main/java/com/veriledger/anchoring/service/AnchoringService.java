package com.veriledger.anchoring.service;

import com.veriledger.anchoring.dto.AnchorMerkleRootRequest;
import com.veriledger.anchoring.dto.AnchorVerificationResponse;
import com.veriledger.anchoring.dto.AuditCheckpointResponse;
import com.veriledger.anchoring.dto.ExternalAnchorResponse;

import java.util.List;
import java.util.UUID;

public interface AnchoringService {

    AuditCheckpointResponse anchorLatestAuditCheckpoint(UUID actorUserId);

    AnchorVerificationResponse verifyAuditCheckpoint(UUID checkpointId);

    AnchorVerificationResponse checkAuditCheckpoint(UUID checkpointId);

    List<AuditCheckpointResponse> listAuditCheckpoints();

    ExternalAnchorResponse anchorSnapshotMerkleRoot(UUID actorUserId, AnchorMerkleRootRequest request);

    AnchorVerificationResponse verifySnapshotMerkleAnchor(UUID snapshotId, String candidateMerkleRoot);

    AnchorVerificationResponse checkSnapshotMerkleAnchor(UUID snapshotId, String candidateMerkleRoot);

    List<ExternalAnchorResponse> listExternalAnchors();
}
