package com.veriledger.attestation.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Shared canonical payload serializer and Ed25519 signature verifier
 * interoperable with Node.js {@code crypto.sign(null, ...)} SPKI keys.
 */
public final class Ed25519AttestationCrypto {

    private static final HexFormat HEX = HexFormat.of();

    private Ed25519AttestationCrypto() {
    }

    public static String canonicalPayload(
            String institution,
            UUID snapshotId,
            long assetAmountMinor,
            String currency,
            boolean available,
            String accountScope,
            Instant issuedAt,
            Instant expiresAt,
            String keyId) {
        return String.join("|",
                institution.trim(),
                snapshotId.toString(),
                String.valueOf(assetAmountMinor),
                currency.trim().toUpperCase(),
                String.valueOf(available),
                accountScope.trim(),
                String.valueOf(issuedAt.truncatedTo(ChronoUnit.MILLIS).toEpochMilli()),
                String.valueOf(expiresAt.truncatedTo(ChronoUnit.MILLIS).toEpochMilli()),
                keyId.trim()
        );
    }

    public static String sha256Hex(String canonicalPayload) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(canonicalPayload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static PublicKey decodeSpkiPublicKey(String publicKeyBase64) {
        try {
            byte[] der = Base64.getDecoder().decode(publicKeyBase64.trim());
            KeyFactory keyFactory = KeyFactory.getInstance("Ed25519");
            return keyFactory.generatePublic(new X509EncodedKeySpec(der));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid Ed25519 X.509 SPKI public key", ex);
        }
    }

    public static boolean verifySignature(String publicKeyBase64, String canonicalPayload, String signatureBase64) {
        try {
            PublicKey publicKey = decodeSpkiPublicKey(publicKeyBase64);
            byte[] signatureBytes = Base64.getDecoder().decode(signatureBase64.trim());
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(publicKey);
            verifier.update(canonicalPayload.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(signatureBytes);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return false;
        }
    }
}
