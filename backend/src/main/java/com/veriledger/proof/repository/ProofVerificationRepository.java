package com.veriledger.proof.repository;

import com.veriledger.proof.entity.ProofVerification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProofVerificationRepository extends JpaRepository<ProofVerification, UUID> {

    List<ProofVerification> findAllByProofIdOrderByVerifiedAtDesc(UUID proofId);
}
