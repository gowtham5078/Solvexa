package com.veriledger.proof.service;

import com.veriledger.proof.engine.ZkEngineClient;
import com.veriledger.proof.entity.CircuitVersion;
import com.veriledger.proof.repository.CircuitVersionRepository;
import com.veriledger.proof.repository.ProofRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Component
public class CircuitRegistryInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CircuitRegistryInitializer.class);

    private final ZkEngineClient zkEngineClient;
    private final CircuitVersionRepository circuitVersionRepository;
    private final ProofRecordRepository proofRecordRepository;

    public CircuitRegistryInitializer(
            ZkEngineClient zkEngineClient,
            CircuitVersionRepository circuitVersionRepository) {
        this(zkEngineClient, circuitVersionRepository, null);
    }

    @Autowired
    public CircuitRegistryInitializer(
            ZkEngineClient zkEngineClient,
            CircuitVersionRepository circuitVersionRepository,
            ProofRecordRepository proofRecordRepository) {
        this.zkEngineClient = zkEngineClient;
        this.circuitVersionRepository = circuitVersionRepository;
        this.proofRecordRepository = proofRecordRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Optional<ZkEngineClient.CircuitArtifactsMetadata> maybeMeta = zkEngineClient.loadBuiltArtifacts();
        if (maybeMeta.isEmpty()) {
            log.warn("No compiled ZK circuit metadata found; skipping automatic circuit registry sync");
            return;
        }
        ZkEngineClient.CircuitArtifactsMetadata meta = maybeMeta.get();
        Optional<CircuitVersion> existing = circuitVersionRepository.findByCircuitVersion(meta.circuitVersion());
        if (existing.isEmpty()) {
            circuitVersionRepository.save(new CircuitVersion(
                    UUID.randomUUID(),
                    meta.circuitVersion(),
                    meta.vkeyVersion(),
                    meta.proofProtocol(),
                    meta.publicInputSchemaVersion(),
                    meta.treeDepth(),
                    meta.maxLeaves(),
                    meta.vkeySha256(),
                    meta.verificationKeyJson(),
                    true
            ));
            log.info("Registered ZK circuit version={} vkey={} sha256={}",
                    meta.circuitVersion(), meta.vkeyVersion(), meta.vkeySha256());
        } else {
            CircuitVersion current = existing.get();
            if (!meta.vkeySha256().equalsIgnoreCase(current.getVkeySha256())) {
                boolean hasHistoricalProofs = proofRecordRepository != null
                        && proofRecordRepository.existsByCircuitVersionAndVkeySha256(
                        current.getCircuitVersion(), current.getVkeySha256());
                if (hasHistoricalProofs) {
                    throw new IllegalStateException(
                            "Verification key SHA-256 changed for circuit " + current.getCircuitVersion()
                                    + " while historical proofs depend on sha256=" + current.getVkeySha256()
                                    + "; bump circuitVersion/vkeyVersion instead of mutating an existing key.");
                }
                current.updateVerificationKey(meta.vkeySha256(), meta.verificationKeyJson());
                log.info("Synchronized unused verification key for circuit={} vkey={} sha256={}",
                        meta.circuitVersion(), meta.vkeyVersion(), meta.vkeySha256());
            }
        }
    }
}
