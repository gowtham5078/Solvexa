package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.attestation.entity.BankKeyStatus;
import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.identity.security.JwtService;
import com.veriledger.merkle.dto.MerkleInclusionProofResponse;
import com.veriledger.merkle.dto.MerkleTreeResponse;
import com.veriledger.merkle.dto.ProofVerificationResult;
import com.veriledger.merkle.service.MerkleSumTreeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_sec16_bench;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.rate-limit.enabled=false",
        "app.redis.enabled=false"
})
class Section16HardeningAndBenchmarkTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private MerkleSumTreeService merkleSumTreeService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void bankKeyLifecycleRotationCompromiseAndHistoricalPolicyWorkEndToEnd() throws Exception {
        User admin = userRepository.save(new User(
                "Key Admin",
                "keyadmin@sec16.test",
                passwordEncoder.encode("AdminPass123!"),
                Role.ADMIN
        ));
        User auditor = userRepository.save(new User(
                "Key Auditor",
                "keyauditor@sec16.test",
                passwordEncoder.encode("AuditPass123!"),
                Role.AUDITOR
        ));
        User customer = userRepository.save(new User(
                "Solvent Customer",
                "cust@sec16.test",
                passwordEncoder.encode("CustPass123!"),
                Role.CUSTOMER
        ));

        String adminToken = jwtService.generateToken(admin);
        String auditorToken = jwtService.generateToken(auditor);
        String custToken = jwtService.generateToken(customer);

        // Open customer account & deposit
        MvcResult accRes = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + custToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String accountId = objectMapper.readTree(accRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + custToken)
                        .header("Idempotency-Key", "sec16-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + accountId + "\",\"amountMinor\":500000,\"currency\":\"INR\"}"))
                .andExpect(status().isCreated());

        // Generate snapshot, assign auditor, approve, promote
        MvcResult snapRes = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\",\"reason\":\"Sec16 lifecycle verification\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String snapshotId = objectMapper.readTree(snapRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "auditorId", auditor.getId().toString()))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/review")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"findings\":\"All completeness checks passed\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/eligible-for-proof")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/eligible-for-proof")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Build Merkle tree & external anchor
        MvcResult treeRes = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        String merkleRoot = objectMapper.readTree(treeRes.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", merkleRoot))))
                .andExpect(status().isCreated());

        // Generate Key A (v1) & Key B (v2)
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair keyA = kpg.generateKeyPair();
        KeyPair keyB = kpg.generateKeyPair();
        String pubA = Base64.getEncoder().encodeToString(keyA.getPublic().getEncoded());
        String pubB = Base64.getEncoder().encodeToString(keyB.getPublic().getEncoded());

        Instant validFrom = Instant.now().minus(1, ChronoUnit.DAYS);
        Instant validUntil = Instant.now().plus(30, ChronoUnit.DAYS);
        String keyIdA = "sec16-key-a";
        String keyIdB = "sec16-key-b";

        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Custodian Bank",
                                "keyId", keyIdA,
                                "publicKeyBase64", pubA,
                                "validFrom", validFrom.toString(),
                                "validUntil", validUntil.toString()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value(BankKeyStatus.ACTIVE.name()));

        // Also verify expired key registration & rejection
        String expiredKeyId = "sec16-expired";
        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Custodian Bank",
                                "keyId", expiredKeyId,
                                "publicKeyBase64", pubA,
                                "validFrom", Instant.now().minus(10, ChronoUnit.DAYS).toString(),
                                "validUntil", Instant.now().minus(1, ChronoUnit.HOURS).toString()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value(BankKeyStatus.EXPIRED.name()));

        // Submit signed attestation with Key A
        Instant issuedAt = Instant.now().minusSeconds(30);
        Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
        String payloadA = Ed25519AttestationCrypto.canonicalPayload(
                "Custodian Bank", UUID.fromString(snapshotId), 750000L, "INR",
                true, "POOLED_CUSTOMER_TRUST_INR", issuedAt, expiresAt, keyIdA);
        String sigA = signEd25519(keyA, payloadA);

        // Invalid signature check -> 422
        mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Custodian Bank",
                                "snapshotId", snapshotId,
                                "assetAmountMinor", 750000L,
                                "currency", "INR",
                                "available", true,
                                "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                                "issuedAt", issuedAt.toString(),
                                "expiresAt", expiresAt.toString(),
                                "keyId", keyIdA,
                                "signature", sigA.replace('A', 'B').equals(sigA) ? "AAAA" : sigA.substring(0, sigA.length() - 2) + "AA"))))
                .andExpect(status().isUnprocessableEntity());

        // Valid signature check -> 201
        mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Custodian Bank",
                                "snapshotId", snapshotId,
                                "assetAmountMinor", 750000L,
                                "currency", "INR",
                                "available", true,
                                "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                                "issuedAt", issuedAt.toString(),
                                "expiresAt", expiresAt.toString(),
                                "keyId", keyIdA,
                                "signature", sigA))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        // Generate ZK solvency proof under Key A
        MvcResult proofRes = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("VERIFIED_SOLVENT"))
                .andReturn();
        String proofId = objectMapper.readTree(proofRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // Routine Key Rotation: A -> B (A becomes SUPERSEDED, replacementKeyId = keyIdB)
        mockMvc.perform(post("/api/v1/attestations/keys/" + keyIdA + "/rotate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "newKeyId", keyIdB,
                                "publicKeyBase64", pubB,
                                "validFrom", validFrom.toString(),
                                "validUntil", validUntil.toString(),
                                "reason", "Scheduled quarterly HSM rotation"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value(BankKeyStatus.ACTIVE.name()));

        // Historical proof signed by routinely rotated SUPERSEDED Key A STILL verifies VERIFIED_SOLVENT!
        mockMvc.perform(post("/api/v1/proofs/" + proofId + "/verify")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VERIFIED_SOLVENT"));

        // Attempting new attestation submission with SUPERSEDED Key A is rejected!
        mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Custodian Bank",
                                "snapshotId", snapshotId,
                                "assetAmountMinor", 750000L,
                                "currency", "INR",
                                "available", true,
                                "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                                "issuedAt", issuedAt.toString(),
                                "expiresAt", expiresAt.toString(),
                                "keyId", keyIdA,
                                "signature", sigA))))
                .andExpect(status().isUnprocessableEntity());

        // Mark Key A COMPROMISED -> retroactively revokes Key A attestations & fails historical proof verification!
        mockMvc.perform(post("/api/v1/attestations/keys/" + keyIdA + "/compromise")
                        .param("reason", "Leak detected on archival node")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(BankKeyStatus.COMPROMISED.name()))
                .andExpect(jsonPath("$.data.revoked").value(true));

        mockMvc.perform(post("/api/v1/proofs/" + proofId + "/verify")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("MISSING_ATTESTATION"))
                .andExpect(jsonPath("$.data.solvent").value(false));
    }

    @Test
    void tokenVersionInvalidationAndFailedLoginLockoutEnforced() throws Exception {
        User target = userRepository.save(new User(
                "Lockout Test",
                "lockout@sec16.test",
                passwordEncoder.encode("CorrectPass123!"),
                Role.CUSTOMER
        ));
        String initialJwt = jwtService.generateToken(target);

        // Initial token works
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + initialJwt))
                .andExpect(status().isOk());

        // Change password -> increments tokenVersion -> old JWT immediately rejected!
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .header("Authorization", "Bearer " + initialJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "CorrectPass123!",
                                "newPassword", "NewBetterPass123!",
                                "confirmPassword", "NewBetterPass123!"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + initialJwt))
                .andExpect(status().isUnauthorized());

        // 5 consecutive failed logins trigger temporary account lock
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"lockout@sec16.test\",\"password\":\"WrongPass!\"}"))
                    .andExpect(status().isUnauthorized());
        }

        // 6th attempt with even the NEW valid password is blocked by lockout (403)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"lockout@sec16.test\",\"password\":\"NewBetterPass123!\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void benchmarkScalableMerkleSumTreeAcross16to10000Leaves() {
        User owner = userRepository.save(new User(
                "Benchmark Owner",
                "bench@sec16.test",
                passwordEncoder.encode("BenchPass123!"),
                Role.CUSTOMER
        ));
        int[] counts = {16, 100, 1000, 10000};
        System.out.println("=== SOLVEXA MERKLE SUM TREE BENCHMARK (Java + Persistable Batching) ===");
        System.out.println("Customers | PaddedLeaves | Depth | TotalNodes | Build+DB(ms) | HeapDelta(MB) | ProofGen(ms) | ProofVerify(ms)");

        for (int customerCount : counts) {
            UUID snapshotId = seedSyntheticSnapshotWithAccounts(owner.getId(), customerCount);
            Runtime rt = Runtime.getRuntime();
            System.gc();
            long memBefore = rt.totalMemory() - rt.freeMemory();

            long t0 = System.nanoTime();
            MerkleTreeResponse built = merkleSumTreeService.buildTreeForSnapshot(owner.getId(), snapshotId);
            long buildMs = (System.nanoTime() - t0) / 1_000_000L;

            long memAfter = rt.totalMemory() - rt.freeMemory();
            double heapDeltaMb = Math.max(0.0, (memAfter - memBefore) / (1024.0 * 1024.0));

            UUID sampleAccountId = jdbcTemplate.queryForObject(
                    "SELECT account_id FROM snapshot_balances WHERE snapshot_id = ? ORDER BY account_number ASC LIMIT 1",
                    UUID.class, snapshotId);

            long t1 = System.nanoTime();
            MerkleInclusionProofResponse inclusionProof =
                    merkleSumTreeService.getCustomerInclusionProof(snapshotId, sampleAccountId, owner.getId(), Role.ADMIN);
            long proofGenMs = Math.max(1L, (System.nanoTime() - t1) / 1_000_000L);

            long t2 = System.nanoTime();
            ProofVerificationResult verifyResult = merkleSumTreeService.verifyInclusionProof(inclusionProof);
            long proofVerifyMs = Math.max(1L, (System.nanoTime() - t2) / 1_000_000L);

            assertThat(verifyResult.valid()).isTrue();
            assertThat(built.rootSumMinor()).isEqualTo(customerCount * 1000L);

            int totalNodes = built.leafCount() * 2 - 1;
            System.out.printf("%9d | %12d | %5d | %10d | %12d | %13.2f | %12d | %15d%n",
                    customerCount, built.leafCount(), built.treeDepth(), totalNodes,
                    buildMs, heapDeltaMb, proofGenMs, proofVerifyMs);
        }
    }

    private UUID seedSyntheticSnapshotWithAccounts(UUID userId, int count) {
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);
        UUID snapshotId = UUID.randomUUID();
        long liabilities = count * 1000L;

        jdbcTemplate.update(
                "INSERT INTO financial_snapshots (id, currency, cutoff_time, ledger_watermark, account_count, total_liabilities_minor, total_bank_assets_minor, status, reconciliation_passed, supersedes_snapshot_id, creation_reason, population_evidence, created_by, created_at, review_status) VALUES (?, 'INR', ?, ?, ?, ?, ?, 'COMPLETED', TRUE, NULL, 'Bench', '{}', ?, ?, 'APPROVED')",
                snapshotId, ts, count + 1L, count, liabilities, liabilities + 50000L, userId, ts);

        List<Object[]> accountRows = new ArrayList<>(count);
        List<Object[]> ledgerRows = new ArrayList<>(count);
        List<Object[]> balanceRows = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            UUID accId = UUID.randomUUID();
            UUID laId = UUID.randomUUID();
            String accNum = String.format("B%08d%06d", count, i);
            String laName = "BENCH_LIAB_" + accNum + "_" + accId.toString().substring(0, 8);
            accountRows.add(new Object[]{accId, userId, accNum, ts});
            ledgerRows.add(new Object[]{laId, laName, accId, ts});
            balanceRows.add(new Object[]{UUID.randomUUID(), snapshotId, accId, laId, accNum});
        }

        jdbcTemplate.batchUpdate(
                "INSERT INTO accounts (id, user_id, account_number, currency, status, created_at) VALUES (?, ?, ?, 'INR', 'ACTIVE', ?)",
                accountRows);
        jdbcTemplate.batchUpdate(
                "INSERT INTO ledger_accounts (id, account_name, account_type, owner_account_id, currency, status, created_at) VALUES (?, ?, 'CUSTOMER_DEPOSIT_LIABILITY', ?, 'INR', 'ACTIVE', ?)",
                ledgerRows);
        jdbcTemplate.batchUpdate(
                "INSERT INTO snapshot_balances (id, snapshot_id, account_id, ledger_account_id, account_number, currency, total_credits_minor, total_debits_minor, balance_minor) VALUES (?, ?, ?, ?, ?, 'INR', 1000, 0, 1000)",
                balanceRows);

        return snapshotId;
    }

    private String signEd25519(KeyPair pair, String canonicalPayload) throws Exception {
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(pair.getPrivate());
        sig.update(canonicalPayload.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sig.sign());
    }
}
