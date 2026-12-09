package com.veriledger.anchoring.dto;

import java.time.Instant;
import java.util.UUID;

public record AnchorVerificationResponse(
        boolean valid,
        UUID anchorId,
        String message,
        Instant verifiedAt
) {
    public static AnchorVerificationResponse ok(UUID anchorId, String message) {
        return new AnchorVerificationResponse(true, anchorId, message, Instant.now());
    }

    public static AnchorVerificationResponse mismatch(UUID anchorId, String message) {
        return new AnchorVerificationResponse(false, anchorId, message, Instant.now());
    }
}
