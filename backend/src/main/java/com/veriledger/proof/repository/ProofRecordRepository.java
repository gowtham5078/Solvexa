package com.veriledger.proof.repository;

import com.veriledger.proof.entity.ProofRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProofRecordRepository extends JpaRepository<ProofRecord, UUID> {

    List<ProofRecord> findAllBySnapshotIdOrderByGeneratedAtDesc(UUID snapshotId);

    Optional<ProofRecord> findFirstBySnapshotIdOrderByGeneratedAtDesc(UUID snapshotId);

    Optional<ProofRecord> findFirstByOrderByGeneratedAtDesc();

    List<ProofRecord> findAllByOrderByGeneratedAtDesc();

    boolean existsByCircuitVersionAndVkeySha256(String circuitVersion, String vkeySha256);
}
