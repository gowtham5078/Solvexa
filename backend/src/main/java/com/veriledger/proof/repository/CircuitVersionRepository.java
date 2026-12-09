package com.veriledger.proof.repository;

import com.veriledger.proof.entity.CircuitVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CircuitVersionRepository extends JpaRepository<CircuitVersion, UUID> {

    Optional<CircuitVersion> findByCircuitVersion(String circuitVersion);

    Optional<CircuitVersion> findByCircuitVersionAndVkeyVersionAndActiveTrue(
            String circuitVersion,
            String vkeyVersion
    );

    Optional<CircuitVersion> findFirstByMaxLeavesGreaterThanEqualAndActiveTrueOrderByTreeDepthAsc(
            int requiredLeaves
    );

    List<CircuitVersion> findAllByOrderByCreatedAtDesc();
}
