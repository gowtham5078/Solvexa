package com.veriledger.proof.dto;

import com.veriledger.proof.entity.CircuitVersion;

import java.time.Instant;
import java.util.UUID;

public record CircuitVersionResponse(
        UUID id,
        String circuitVersion,
        String vkeyVersion,
        String proofProtocol,
        String publicInputSchemaVersion,
        int treeDepth,
        int maxLeaves,
        String vkeySha256,
        boolean active,
        Instant createdAt
) {
    public static CircuitVersionResponse from(CircuitVersion c) {
        return new CircuitVersionResponse(
                c.getId(),
                c.getCircuitVersion(),
                c.getVkeyVersion(),
                c.getProofProtocol(),
                c.getPublicInputSchemaVersion(),
                c.getTreeDepth(),
                c.getMaxLeaves(),
                c.getVkeySha256(),
                c.isActive(),
                c.getCreatedAt()
        );
    }
}
