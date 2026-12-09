package com.veriledger.attestation.crypto;

import java.time.Instant;

/**
 * Abstraction over cryptographic key custody and Ed25519 signature verification.
 * Production deployments should bind an HSM/KMS-backed implementation (AWS KMS / Vault Transit).
 */
public interface KeyCustodyService {

    boolean verifySignature(String publicKeyBase64, String canonicalPayload, String signatureBase64);

    void validatePublicKeyFormat(String publicKeyBase64);

    String custodyProviderName();

    boolean isHardwareBacked();

    default void assertWithinValidityWindow(Instant validFrom, Instant validUntil, Instant referenceTime) {
        if (referenceTime.isBefore(validFrom) || referenceTime.isAfter(validUntil)) {
            throw new IllegalStateException("Key is outside configured validity window");
        }
    }
}
