package com.veriledger.proof.engine;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface ZkEngineClient {

    Optional<CircuitArtifactsMetadata> loadBuiltArtifacts();

    ProveOutput generateProof(Map<String, Object> witnessInput);

    VerifyOutput verifyProof(String proofJson, List<String> publicSignals, String verificationKeyJson);

    record CircuitArtifactsMetadata(
            String circuitVersion,
            String vkeyVersion,
            String proofProtocol,
            String publicInputSchemaVersion,
            int treeDepth,
            int maxLeaves,
            String vkeySha256,
            String verificationKeyJson
    ) {
    }

    record ProveOutput(
            String proofJson,
            List<String> publicSignals,
            long generationTimeMs
    ) {
    }

    record VerifyOutput(
            boolean valid,
            String reason
    ) {
    }
}
