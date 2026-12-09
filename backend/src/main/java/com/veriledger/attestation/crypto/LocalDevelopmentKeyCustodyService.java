package com.veriledger.attestation.crypto;

import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import org.springframework.stereotype.Component;

/**
 * Development software-based key custody verifier delegating to JVM Ed25519 primitives.
 * Private keys never leave the external issuing bank or hardware signer.
 */
@Component
public class LocalDevelopmentKeyCustodyService implements KeyCustodyService {

    @Override
    public boolean verifySignature(String publicKeyBase64, String canonicalPayload, String signatureBase64) {
        return Ed25519AttestationCrypto.verifySignature(publicKeyBase64, canonicalPayload, signatureBase64);
    }

    @Override
    public void validatePublicKeyFormat(String publicKeyBase64) {
        Ed25519AttestationCrypto.decodeSpkiPublicKey(publicKeyBase64);
    }

    @Override
    public String custodyProviderName() {
        return "JVM_ED25519_PUBLIC_VERIFIER";
    }

    @Override
    public boolean isHardwareBacked() {
        return false;
    }
}
