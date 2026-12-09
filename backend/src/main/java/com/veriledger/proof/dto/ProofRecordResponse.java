package com.veriledger.proof.dto;

import com.veriledger.proof.entity.ProofRecord;
import com.veriledger.proof.entity.ProofStatus;

import java.time.Instant;
import java.util.UUID;

public record ProofRecordResponse(
        UUID id,
        UUID snapshotId,
        UUID merkleTreeId,
        UUID attestationId,
        String circuitVersion,
        String vkeyVersion,
        String proofProtocol,
        String publicInputSchemaVersion,
        String merkleRoot,
        String attestationDigest,
        long totalLiabilitiesMinor,
        long attestedAssetsMinor,
        boolean solvent,
        ProofStatus status,
        String proofJson,
        String publicInputsJson,
        String proofHash,
        long generationTimeMs,
        UUID generatedBy,
        Instant generatedAt
) {
    public static ProofRecordResponse from(ProofRecord p) {
        return new ProofRecordResponse(
                p.getId(),
                p.getSnapshotId(),
                p.getMerkleTreeId(),
                p.getAttestationId(),
                p.getCircuitVersion(),
                p.getVkeyVersion(),
                p.getProofProtocol(),
                p.getPublicInputSchemaVersion(),
                p.getMerkleRoot(),
                p.getAttestationDigest(),
                p.getTotalLiabilitiesMinor(),
                p.getAttestedAssetsMinor(),
                p.isSolvent(),
                p.getStatus(),
                p.getProofJson(),
                p.getPublicInputsJson(),
                p.getProofHash(),
                p.getGenerationTimeMs(),
                p.getGeneratedBy(),
                p.getGeneratedAt()
        );
    }
}
