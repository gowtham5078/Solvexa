package com.veriledger.attestation.repository;

import com.veriledger.attestation.entity.AttestationStatus;
import com.veriledger.attestation.entity.BankAttestation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BankAttestationRepository extends JpaRepository<BankAttestation, UUID> {

    List<BankAttestation> findAllBySnapshotIdOrderByVerifiedAtDesc(UUID snapshotId);

    Optional<BankAttestation> findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(
            UUID snapshotId,
            AttestationStatus status
    );

    boolean existsByAttestationDigestAndStatus(String attestationDigest, AttestationStatus status);

    List<BankAttestation> findAllByKeyIdAndStatus(String keyId, AttestationStatus status);
}
