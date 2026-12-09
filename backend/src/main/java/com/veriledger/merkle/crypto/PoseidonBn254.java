package com.veriledger.merkle.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Circom-compatible Poseidon hash over the BN254 scalar field (t=6, 5 inputs),
 * using the exact round constants and MDS matrix from {@code circomlibjs}.
 */
public final class PoseidonBn254 {

    public static final BigInteger FIELD_PRIME = new BigInteger(
            "21888242871839275222246405745257275088548364400416034343698204186575808495617"
    );
    public static final String HASH_ALGORITHM = "POSEIDON-BN254-V1";

    public static final BigInteger DOMAIN_LEAF = BigInteger.ONE;
    public static final BigInteger DOMAIN_EMPTY_LEAF = BigInteger.TWO;
    public static final BigInteger DOMAIN_NODE = BigInteger.valueOf(3L);

    private static final int T = 6; // 5 inputs + 1 capacity element
    private static final int N_ROUNDS_F = 8;
    private static final int N_ROUNDS_P = 60;
    private static final BigInteger[] C;
    private static final BigInteger[][] M;
    private static final SecureRandom RANDOM = new SecureRandom();

    static {
        try (InputStream is = PoseidonBn254.class.getResourceAsStream("/crypto/poseidon_constants_t6.json")) {
            if (is == null) {
                throw new IllegalStateException("Missing /crypto/poseidon_constants_t6.json resource");
            }
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(is);
            JsonNode cNode = root.get("C");
            JsonNode mNode = root.get("M");
            C = new BigInteger[cNode.size()];
            for (int i = 0; i < cNode.size(); i++) {
                C[i] = parseConstant(cNode.get(i).asText());
            }
            M = new BigInteger[T][T];
            for (int i = 0; i < T; i++) {
                for (int j = 0; j < T; j++) {
                    M[i][j] = parseConstant(mNode.get(i).get(j).asText());
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load Poseidon BN254 constants", ex);
        }
    }

    private PoseidonBn254() {
    }

    public static BigInteger hash5(
            BigInteger in0,
            BigInteger in1,
            BigInteger in2,
            BigInteger in3,
            BigInteger in4) {
        BigInteger[] state = new BigInteger[]{
                BigInteger.ZERO,
                modField(in0),
                modField(in1),
                modField(in2),
                modField(in3),
                modField(in4)
        };

        int totalRounds = N_ROUNDS_F + N_ROUNDS_P;
        for (int r = 0; r < totalRounds; r++) {
            for (int i = 0; i < T; i++) {
                state[i] = state[i].add(C[r * T + i]).mod(FIELD_PRIME);
            }

            if (r < N_ROUNDS_F / 2 || r >= N_ROUNDS_F / 2 + N_ROUNDS_P) {
                for (int i = 0; i < T; i++) {
                    state[i] = pow5(state[i]);
                }
            } else {
                state[0] = pow5(state[0]);
            }

            BigInteger[] next = new BigInteger[T];
            for (int i = 0; i < T; i++) {
                BigInteger acc = BigInteger.ZERO;
                for (int j = 0; j < T; j++) {
                    acc = acc.add(M[i][j].multiply(state[j]));
                }
                next[i] = acc.mod(FIELD_PRIME);
            }
            state = next;
        }
        return state[0];
    }

    public static String hashCustomerLeaf(UUID snapshotId, UUID accountId, long balanceMinor, String saltHex) {
        if (balanceMinor < 0) {
            throw new IllegalArgumentException("Customer balance cannot be negative in Merkle leaf");
        }
        BigInteger salt = new BigInteger(saltHex, 16);
        BigInteger h = hash5(
                DOMAIN_LEAF,
                uuidToField(snapshotId),
                uuidToField(accountId),
                BigInteger.valueOf(balanceMinor),
                salt
        );
        return toHex64(h);
    }

    public static String hashEmptyLeaf(UUID snapshotId) {
        BigInteger h = hash5(
                DOMAIN_EMPTY_LEAF,
                uuidToField(snapshotId),
                BigInteger.ZERO,
                BigInteger.ZERO,
                BigInteger.ZERO
        );
        return toHex64(h);
    }

    public static String hashParentNode(String leftHashHex, long leftSumMinor, String rightHashHex, long rightSumMinor) {
        BigInteger h = hash5(
                DOMAIN_NODE,
                new BigInteger(leftHashHex, 16),
                BigInteger.valueOf(leftSumMinor),
                new BigInteger(rightHashHex, 16),
                BigInteger.valueOf(rightSumMinor)
        );
        return toHex64(h);
    }

    /**
     * Maps a UUID deterministically into a 248-bit integer strictly smaller than {@link #FIELD_PRIME}.
     */
    public static BigInteger uuidToField(UUID uuid) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(uuid.toString().getBytes(StandardCharsets.UTF_8));
            digest[0] = 0; // Keep top byte 0 -> 248 bits < BN254 prime
            return new BigInteger(1, digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /**
     * Maps a 64-char hex digest deterministically into a 248-bit integer strictly smaller than {@link #FIELD_PRIME}.
     */
    public static BigInteger hexToField248(String hex) {
        String clean = hex == null ? "" : hex.trim();
        if (clean.length() != 64) {
            throw new IllegalArgumentException("Expected 64-character hex digest");
        }
        byte[] raw = HexFormat.of().parseHex(clean);
        raw[0] = 0;
        return new BigInteger(1, raw);
    }

    public static String randomSaltHex() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        bytes[0] = 0; // 248-bit field element strictly < BN254 prime
        return toHex64(new BigInteger(1, bytes));
    }

    public static String toHex64(BigInteger value) {
        String hex = modField(value).toString(16);
        if (hex.length() > 64) {
            throw new IllegalStateException("Field element hex exceeded 64 chars");
        }
        return "0".repeat(64 - hex.length()) + hex;
    }

    private static BigInteger modField(BigInteger v) {
        BigInteger r = v.mod(FIELD_PRIME);
        return r.signum() < 0 ? r.add(FIELD_PRIME) : r;
    }

    private static BigInteger pow5(BigInteger a) {
        BigInteger a2 = a.multiply(a).mod(FIELD_PRIME);
        BigInteger a4 = a2.multiply(a2).mod(FIELD_PRIME);
        return a4.multiply(a).mod(FIELD_PRIME);
    }

    private static BigInteger parseConstant(String text) {
        if (text.startsWith("0x") || text.startsWith("0X")) {
            return new BigInteger(text.substring(2), 16).mod(FIELD_PRIME);
        }
        return new BigInteger(text).mod(FIELD_PRIME);
    }
}
