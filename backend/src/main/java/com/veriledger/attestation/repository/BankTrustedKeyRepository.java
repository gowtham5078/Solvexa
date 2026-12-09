package com.veriledger.attestation.repository;

import com.veriledger.attestation.entity.BankTrustedKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BankTrustedKeyRepository extends JpaRepository<BankTrustedKey, UUID> {

    Optional<BankTrustedKey> findByKeyId(String keyId);

    boolean existsByKeyId(String keyId);

    List<BankTrustedKey> findAllByOrderByCreatedAtDesc();
}
