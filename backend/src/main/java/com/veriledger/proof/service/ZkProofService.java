package com.veriledger.proof.service;

import com.veriledger.proof.dto.CircuitVersionResponse;
import com.veriledger.proof.dto.ProofRecordResponse;
import com.veriledger.proof.dto.ProofVerificationResponse;
import com.veriledger.proof.dto.VerifySubmittedProofRequest;

import java.util.List;
import java.util.UUID;

public interface ZkProofService {

    void validateProofGenerationEligibility(UUID snapshotId);

    ProofRecordResponse generateSolvencyProof(UUID actorUserId, UUID snapshotId);

    ProofRecordResponse getProof(UUID proofId);

    List<ProofRecordResponse> listProofsForSnapshot(UUID snapshotId);

    List<ProofRecordResponse> listPublishedProofs();

    ProofVerificationResponse verifyProofById(UUID actorUserId, UUID proofId);

    ProofVerificationResponse verifySubmittedProof(UUID actorUserId, VerifySubmittedProofRequest request);

    List<CircuitVersionResponse> listCircuitVersions();

    List<ProofVerificationResponse> listVerificationsForProof(UUID proofId);
}
