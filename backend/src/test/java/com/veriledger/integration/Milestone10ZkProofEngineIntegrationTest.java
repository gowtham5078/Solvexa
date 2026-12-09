package com.veriledger.integration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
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
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m10_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
class Milestone10ZkProofEngineIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AuditService auditService;

    @Test
    void groth16SolvencyProofGenerationIndependentVerificationAndTamperDetection() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice M10", "alice.m10@veriledger.test");
        CustomerSession bob = registerAndCreateAccount("Bob M10", "bob.m10@veriledger.test");
        deposit(alice, 450_000L);
        deposit(bob, 200_000L);

        UserSession admin = createUserAndLogin("Admin M10", "admin.m10@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor M10", "auditor.m10@veriledger.test", Role.AUDITOR);

        // 1. Registered Circom circuit version is available via API
        mockMvc.perform(get("/api/v1/proofs/circuits")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].circuitVersion").value("SOLVENCY_MST_D4_V1"))
                .andExpect(jsonPath("$.data[0].vkeyVersion").value("GROTH16_BN254_VK_V1"))
                .andExpect(jsonPath("$.data[0].proofProtocol").value("GROTH16_BN254"))
                .andExpect(jsonPath("$.data[0].active").value(true));

        // 2. Register trusted bank Ed25519 key
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair bankKeyPair = kpg.generateKeyPair();
        String keyId = "bank-m10-" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "keyId", keyId,
                                "publicKeyBase64", Base64.getEncoder().encodeToString(bankKeyPair.getPublic().getEncoded()),
                                "validFrom", Instant.now().minus(1, ChronoUnit.DAYS),
                                "validUntil", Instant.now().plus(30, ChronoUnit.DAYS)
                        ))))
                .andExpect(status().isCreated());

        // 3. Snapshot 1 (liabilities = 650,000): approve -> build Merkle tree -> anchor root
        UUID snapshot1 = generateSnapshot(admin.token());
        assignAndApprove(admin.token(), auditor, snapshot1);
        String root1 = buildMerkleTreeAndAnchor(admin.token(), admin.token(), snapshot1);

        // Proof generation without bank attestation must fail cleanly (422)
        mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshot1 + "/generate")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isUnprocessableEntity());

        // 4. Submit sufficient bank attestation (assets = 750,000 >= 650,000) and generate Groth16 proof (ADMIN only)
        UUID att1 = submitAttestation(admin.token(), snapshot1, 750_000L, keyId, bankKeyPair.getPrivate());

        MvcResult genRes1 = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshot1 + "/generate")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.snapshotId").value(snapshot1.toString()))
                .andExpect(jsonPath("$.data.attestationId").value(att1.toString()))
                .andExpect(jsonPath("$.data.circuitVersion").value("SOLVENCY_MST_D4_V1"))
                .andExpect(jsonPath("$.data.vkeyVersion").value("GROTH16_BN254_VK_V1"))
                .andExpect(jsonPath("$.data.merkleRoot").value(root1))
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(650_000L))
                .andExpect(jsonPath("$.data.attestedAssetsMinor").value(750_000L))
                .andExpect(jsonPath("$.data.solvent").value(true))
                .andExpect(jsonPath("$.data.status").value("VERIFIED_SOLVENT"))
                .andReturn();

        JsonNode proof1Node = objectMapper.readTree(genRes1.getResponse().getContentAsString()).path("data");
        UUID proof1Id = UUID.fromString(proof1Node.path("id").asText());
        String proof1Json = proof1Node.path("proofJson").asText();
        List<String> publicSignals1 = objectMapper.readValue(
                proof1Node.path("publicInputsJson").asText(),
                new TypeReference<>() {
                }
        );
        assertThat(publicSignals1).hasSize(7);
        assertThat(publicSignals1.getFirst()).isEqualTo("1");

        // Ensure individual customer balances are never disclosed in proof DTO JSON
        String rawProofResponse = genRes1.getResponse().getContentAsString();
        assertThat(rawProofResponse).doesNotContain(alice.accountId().toString());
        assertThat(rawProofResponse).doesNotContain(bob.accountId().toString());

        // 5. Customer verifies stored proof -> VERIFIED_SOLVENT
        mockMvc.perform(post("/api/v1/proofs/" + proof1Id + "/verify")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VERIFIED_SOLVENT"))
                .andExpect(jsonPath("$.data.cryptographicallyValid").value(true))
                .andExpect(jsonPath("$.data.solvent").value(true));

        // 6. Independent verification succeeds with matching vkeyVersion and fails on mismatch/tampering
        mockMvc.perform(post("/api/v1/proofs/verify-independent")
                        .header("Authorization", "Bearer " + bob.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshot1,
                                "circuitVersion", "SOLVENCY_MST_D4_V1",
                                "vkeyVersion", "GROTH16_BN254_VK_V1",
                                "proofJson", proof1Json,
                                "publicSignals", publicSignals1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VERIFIED_SOLVENT"))
                .andExpect(jsonPath("$.data.cryptographicallyValid").value(true));

        // Mismatched verification key version -> INVALID_PROOF
        mockMvc.perform(post("/api/v1/proofs/verify-independent")
                        .header("Authorization", "Bearer " + bob.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshot1,
                                "circuitVersion", "SOLVENCY_MST_D4_V1",
                                "vkeyVersion", "GROTH16_BN254_VK_OLD",
                                "proofJson", proof1Json,
                                "publicSignals", publicSignals1
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("INVALID_PROOF"))
                .andExpect(jsonPath("$.data.cryptographicallyValid").value(false));

        // Tampered public signals -> INVALID_PROOF
        List<String> tamperedSignals = new ArrayList<>(publicSignals1);
        tamperedSignals.set(3, "649999");
        mockMvc.perform(post("/api/v1/proofs/verify-independent")
                        .header("Authorization", "Bearer " + bob.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshot1,
                                "circuitVersion", "SOLVENCY_MST_D4_V1",
                                "vkeyVersion", "GROTH16_BN254_VK_V1",
                                "proofJson", proof1Json,
                                "publicSignals", tamperedSignals
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("INVALID_PROOF"))
                .andExpect(jsonPath("$.data.cryptographicallyValid").value(false));

        // 7. Snapshot 2 (liabilities = 950,000, assets = 800,000): proves VERIFIED_NOT_SOLVENT
        deposit(alice, 300_000L);
        UUID snapshot2 = generateSnapshot(admin.token());
        assignAndApprove(admin.token(), auditor, snapshot2);
        buildMerkleTreeAndAnchor(admin.token(), admin.token(), snapshot2);
        UUID att2 = submitAttestation(admin.token(), snapshot2, 800_000L, keyId, bankKeyPair.getPrivate());

        MvcResult genRes2 = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshot2 + "/generate")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(950_000L))
                .andExpect(jsonPath("$.data.attestedAssetsMinor").value(800_000L))
                .andExpect(jsonPath("$.data.solvent").value(false))
                .andExpect(jsonPath("$.data.status").value("VERIFIED_NOT_SOLVENT"))
                .andReturn();

        UUID proof2Id = UUID.fromString(
                objectMapper.readTree(genRes2.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        mockMvc.perform(post("/api/v1/proofs/" + proof2Id + "/verify")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VERIFIED_NOT_SOLVENT"))
                .andExpect(jsonPath("$.data.cryptographicallyValid").value(true))
                .andExpect(jsonPath("$.data.solvent").value(false));

        // 8. Re-verifying proof1 after newer approved snapshot2 exists -> STALE_SNAPSHOT
        mockMvc.perform(post("/api/v1/proofs/" + proof1Id + "/verify")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("STALE_SNAPSHOT"))
                .andExpect(jsonPath("$.data.solvent").value(false));

        // 9. Revoking att2 (ADMIN only; AUDITOR gets 403) causes verify on proof2 -> MISSING_ATTESTATION
        mockMvc.perform(post("/api/v1/attestations/" + att2 + "/revoke")
                        .header("Authorization", "Bearer " + auditor.token())
                        .param("reason", "Bank superseded statement"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/attestations/" + att2 + "/revoke")
                        .header("Authorization", "Bearer " + admin.token())
                        .param("reason", "Bank superseded statement"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/proofs/" + proof2Id + "/verify")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("MISSING_ATTESTATION"))
                .andExpect(jsonPath("$.data.solvent").value(false));

        // Verification log history contains all verification events for proof2
        mockMvc.perform(get("/api/v1/proofs/" + proof2Id + "/verifications")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        // 10. Immutability triggers block UPDATE and DELETE on proof_records and proof_verifications
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE proof_records SET solvent = true"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM proof_records"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE proof_verifications SET solvent = true"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM proof_verifications"))
                .isInstanceOf(DataAccessException.class);

        // 11. Audit hash chain remains valid
        assertThat(auditService.verifyHashChain().valid()).isTrue();
    }

    private String buildMerkleTreeAndAnchor(String adminToken, String auditorToken, UUID snapshotId) throws Exception {
        MvcResult build = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        String rootHash = objectMapper.readTree(build.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", rootHash
                        ))))
                .andExpect(status().isCreated());
        return rootHash;
    }

    private UUID submitAttestation(
            String token,
            UUID snapshotId,
            long assetAmountMinor,
            String keyId,
            PrivateKey privateKey) throws Exception {
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant expiresAt = issuedAt.plus(1, ChronoUnit.HOURS);
        String canonical = Ed25519AttestationCrypto.canonicalPayload(
                "Demo Bank", snapshotId, assetAmountMinor, "INR",
                true, "POOLED_CUSTOMER_TRUST_INR", issuedAt, expiresAt, keyId
        );
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(privateKey);
        s.update(canonical.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(s.sign());

        MvcResult res = mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "snapshotId", snapshotId,
                                "assetAmountMinor", assetAmountMinor,
                                "currency", "INR",
                                "available", true,
                                "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                                "issuedAt", issuedAt,
                                "expiresAt", expiresAt,
                                "keyId", keyId,
                                "signature", signature
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(
                objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText()
        );
    }

    private UUID generateSnapshot(String adminToken) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(
                objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText()
        );
    }

    private void assignAndApprove(String adminToken, UserSession auditor, UUID snapshotId) throws Exception {
        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "auditorId", auditor.userId()
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/review")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "decision", "APPROVED",
                                "findings", "Verified for ZK solvency proof"
                        ))))
                .andExpect(status().isCreated());
    }

    private void deposit(CustomerSession customer, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "m10-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", customer.accountId(),
                                "amountMinor", amountMinor,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());
    }

    private CustomerSession registerAndCreateAccount(String name, String email) throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "email", email,
                                "password", "SecurePass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(reg.getResponse().getContentAsString());
        String token = regJson.path("data").path("accessToken").asText();
        UUID userId = UUID.fromString(regJson.path("data").path("user").path("id").asText());

        MvcResult acc = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        UUID accountId = UUID.fromString(
                objectMapper.readTree(acc.getResponse().getContentAsString()).path("data").path("id").asText()
        );
        return new CustomerSession(userId, token, accountId);
    }

    private UserSession createUserAndLogin(String name, String email, Role role) throws Exception {
        User user = userRepository.save(new User(name, email, passwordEncoder.encode("PrivilegedPass123!"), role));
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "PrivilegedPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(login.getResponse().getContentAsString()).path("data").path("accessToken").asText();
        return new UserSession(user.getId(), token);
    }

    private record CustomerSession(UUID userId, String token, UUID accountId) {
    }

    private record UserSession(UUID userId, String token) {
    }
}
