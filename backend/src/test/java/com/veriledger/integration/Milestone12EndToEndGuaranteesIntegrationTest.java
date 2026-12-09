package com.veriledger.integration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.merkle.dto.MerkleInclusionProofResponse;
import com.veriledger.merkle.dto.MerkleProofStep;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m12_e2e;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.metrics.scrape-token=test-scrape-token-secret"
})
class Milestone12EndToEndGuaranteesIntegrationTest {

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
    void fullAccountingSolvencyAntiTamperingAndMonitoringGuarantees() throws Exception {
        // Step 12.1: Financial accounting scenario
        CustomerSession custA = registerAndCreateAccount("Customer A", "a.m12@veriledger.test");
        CustomerSession custB = registerAndCreateAccount("Customer B", "b.m12@veriledger.test");
        CustomerSession custC = registerAndCreateAccount("Customer C", "c.m12@veriledger.test");

        deposit(custA, 1_000_000L); // Rs 10,000
        deposit(custB, 2_000_000L); // Rs 20,000
        deposit(custC, 1_500_000L); // Rs 15,000
        transfer(custA, custB.accountNumber(), 200_000L); // A -> B Rs 2,000
        withdraw(custC, 500_000L); // C withdraws Rs 5,000

        // Expected ledger-derived balances: A=800,000, B=2,200,000, C=1,000,000; Total=4,000,000
        assertLedgerBalance(custA, 800_000L);
        assertLedgerBalance(custB, 2_200_000L);
        assertLedgerBalance(custC, 1_000_000L);

        UserSession admin = createUserAndLogin("Admin M12", "admin.m12@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor M12", "auditor.m12@veriledger.test", Role.AUDITOR);

        mockMvc.perform(get("/api/v1/admin/ledger/reconcile?currency=INR")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.debitsEqualCredits").value(true))
                .andExpect(jsonPath("$.data.liabilitiesConsistent").value(true))
                .andExpect(jsonPath("$.data.totalCustomerLiabilitiesMinor").value(4_000_000L));

        // Register trusted Ed25519 key + expired key for anti-tampering tests
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair bankKeyPair = kpg.generateKeyPair();
        String validKeyId = "bank-m12-valid";
        registerKey(admin.token(), validKeyId, bankKeyPair, Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS));

        KeyPair expiredKeyPair = kpg.generateKeyPair();
        String expiredKeyId = "bank-m12-expired";
        registerKey(admin.token(), expiredKeyId, expiredKeyPair, Instant.now().minus(10, ChronoUnit.DAYS), Instant.now().minus(1, ChronoUnit.HOURS));

        // Approve snapshot, build Poseidon Merkle Sum Tree, and anchor root
        UUID snapshotId = generateSnapshot(admin.token());
        assignAndApprove(admin.token(), auditor, snapshotId);

        MvcResult treeRes = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rootSumMinor").value(4_000_000L))
                .andReturn();
        String rootHash = objectMapper.readTree(treeRes.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("snapshotId", snapshotId, "merkleRoot", rootHash))))
                .andExpect(status().isCreated());

        // Step 12.2 Scenario A (Solvent): Rs 50,000 assets >= Rs 40,000 liabilities (AUDITOR submission blocked 403; ADMIN submits)
        submitAttestation(auditor.token(), snapshotId, 5_000_000L, validKeyId, bankKeyPair.getPrivate(), true)
                .andExpect(status().isForbidden());
        submitAttestation(admin.token(), snapshotId, 5_000_000L, validKeyId, bankKeyPair.getPrivate(), true)
                .andExpect(status().isCreated());

        MvcResult solventProofRes = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(4_000_000L))
                .andExpect(jsonPath("$.data.attestedAssetsMinor").value(5_000_000L))
                .andExpect(jsonPath("$.data.solvent").value(true))
                .andExpect(jsonPath("$.data.status").value("VERIFIED_SOLVENT"))
                .andReturn();

        JsonNode solventProofNode = objectMapper.readTree(solventProofRes.getResponse().getContentAsString()).path("data");
        UUID solventProofId = UUID.fromString(solventProofNode.path("id").asText());
        String solventProofJson = solventProofNode.path("proofJson").asText();
        List<String> solventSignals = objectMapper.readValue(
                solventProofNode.path("publicInputsJson").asText(),
                new TypeReference<>() {
                }
        );

        mockMvc.perform(post("/api/v1/proofs/" + solventProofId + "/verify")
                        .header("Authorization", "Bearer " + custA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VERIFIED_SOLVENT"))
                .andExpect(jsonPath("$.data.solvent").value(true));

        // Step 12.2 Scenario B (Not Solvent): Rs 30,000 assets < Rs 40,000 liabilities
        UUID insolventAttId = UUID.fromString(objectMapper.readTree(
                submitAttestation(admin.token(), snapshotId, 3_000_000L, validKeyId, bankKeyPair.getPrivate(), true)
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString()
        ).path("data").path("id").asText());

        MvcResult insolventProofRes = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(4_000_000L))
                .andExpect(jsonPath("$.data.attestedAssetsMinor").value(3_000_000L))
                .andExpect(jsonPath("$.data.solvent").value(false))
                .andExpect(jsonPath("$.data.status").value("VERIFIED_NOT_SOLVENT"))
                .andReturn();

        UUID insolventProofId = UUID.fromString(
                objectMapper.readTree(insolventProofRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        mockMvc.perform(post("/api/v1/proofs/" + insolventProofId + "/verify")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("VERIFIED_NOT_SOLVENT"))
                .andExpect(jsonPath("$.data.cryptographicallyValid").value(true))
                .andExpect(jsonPath("$.data.solvent").value(false));

        // Step 12.3 Anti-Tampering Matrix:
        // 1 & 2. Modify / Delete posted ledger entries -> rejected
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE ledger_entries SET amount_minor = 999999"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM ledger_entries"))
                .isInstanceOf(DataAccessException.class);

        // 3. Delete audit event -> rejected
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM audit_events"))
                .isInstanceOf(DataAccessException.class);

        // 4. External checkpoint anchor check + mismatch check on tampered merkle root
        mockMvc.perform(post("/api/v1/anchors/audit-checkpoints")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/anchors/merkle-roots/" + snapshotId + "/verify")
                        .param("candidateMerkleRoot", "0".repeat(64))
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false));

        // 5 & 13. Invalid Merkle inclusion proof (changed balance / bad sibling path) -> rejected
        MvcResult incRes = mockMvc.perform(get("/api/v1/merkle/snapshots/" + snapshotId + "/accounts/" + custA.accountId() + "/proof")
                        .header("Authorization", "Bearer " + custA.token()))
                .andExpect(status().isOk())
                .andReturn();
        MerkleInclusionProofResponse incProof = objectMapper.treeToValue(
                objectMapper.readTree(incRes.getResponse().getContentAsString()).path("data"),
                MerkleInclusionProofResponse.class
        );
        List<MerkleProofStep> badSteps = new ArrayList<>(incProof.siblings());
        badSteps.set(0, new MerkleProofStep(0, badSteps.getFirst().siblingIndex(), badSteps.getFirst().siblingOnLeft(), "f".repeat(64), 0L));
        mockMvc.perform(post("/api/v1/merkle/verify-proof")
                        .header("Authorization", "Bearer " + custA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new MerkleInclusionProofResponse(
                                incProof.snapshotId(), incProof.treeId(), incProof.accountId(),
                                incProof.leafIndex(), incProof.balanceMinor(), incProof.saltHex(),
                                incProof.leafHash(), incProof.rootHash(), incProof.rootSumMinor(),
                                incProof.treeDepth(), incProof.hashAlgorithm(), badSteps
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false));

        // 8. Fabricated bank attestation (forged signature) -> 422 rejected
        submitAttestation(admin.token(), snapshotId, 9_000_000L, validKeyId, expiredKeyPair.getPrivate(), true)
                .andExpect(status().isUnprocessableEntity());

        // 9. Expired bank key -> 422 rejected
        submitAttestation(admin.token(), snapshotId, 5_000_000L, expiredKeyId, expiredKeyPair.getPrivate(), true)
                .andExpect(status().isUnprocessableEntity());

        // 10. Revoked attestation -> MISSING_ATTESTATION
        mockMvc.perform(post("/api/v1/attestations/" + insolventAttId + "/revoke")
                        .header("Authorization", "Bearer " + admin.token())
                        .param("reason", "E2E anti-tampering check"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/proofs/" + insolventProofId + "/verify")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("MISSING_ATTESTATION"));

        // 11. Proof submitted for different snapshot -> INVALID_PROOF
        mockMvc.perform(post("/api/v1/proofs/verify-independent")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", UUID.randomUUID(),
                                "circuitVersion", "SOLVENCY_MST_D4_V1",
                                "vkeyVersion", "GROTH16_BN254_VK_V1",
                                "proofJson", solventProofJson,
                                "publicSignals", solventSignals
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("INVALID_PROOF"));

        // 12. Wrong verification key version -> INVALID_PROOF
        mockMvc.perform(post("/api/v1/proofs/verify-independent")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "circuitVersion", "SOLVENCY_MST_D4_V1",
                                "vkeyVersion", "GROTH16_BN254_VK_UNTRUSTED",
                                "proofJson", solventProofJson,
                                "publicSignals", solventSignals
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("INVALID_PROOF"));

        // Step 12.6: Prometheus monitoring endpoint requires ADMIN or valid scrape token and exposes VeriLedger custom metrics
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus")
                        .header("Authorization", "Bearer wrong-scrape-token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus")
                        .header("Authorization", "Bearer test-scrape-token-secret"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("veriledger_zk_proof_generation")));
        mockMvc.perform(get("/api/v1/admin/overview")
                        .header("X-Metrics-Token", "test-scrape-token-secret"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("veriledger_zk_proof_generation")))
                .andExpect(content().string(containsString("veriledger_snapshots_duration")))
                .andExpect(content().string(containsString("veriledger_zk_proof_verifications")));

        assertThat(auditService.verifyHashChain().valid()).isTrue();
    }

    private void registerKey(String adminToken, String keyId, KeyPair kp, Instant from, Instant until) throws Exception {
        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "keyId", keyId,
                                "publicKeyBase64", Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()),
                                "validFrom", from,
                                "validUntil", until
                        ))))
                .andExpect(status().isCreated());
    }

    private org.springframework.test.web.servlet.ResultActions submitAttestation(
            String auditorToken, UUID snapshotId, long amountMinor, String keyId, PrivateKey pk, boolean available) throws Exception {
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant expiresAt = issuedAt.plus(1, ChronoUnit.HOURS);
        String canonical = Ed25519AttestationCrypto.canonicalPayload(
                "Demo Bank", snapshotId, amountMinor, "INR", available, "POOLED_CUSTOMER_TRUST_INR", issuedAt, expiresAt, keyId
        );
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pk);
        s.update(canonical.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(s.sign());

        return mockMvc.perform(post("/api/v1/attestations")
                .header("Authorization", "Bearer " + auditorToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "institution", "Demo Bank",
                        "snapshotId", snapshotId,
                        "assetAmountMinor", amountMinor,
                        "currency", "INR",
                        "available", available,
                        "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                        "issuedAt", issuedAt,
                        "expiresAt", expiresAt,
                        "keyId", keyId,
                        "signature", signature
                ))));
    }

    private UUID generateSnapshot(String adminToken) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText());
    }

    private void assignAndApprove(String adminToken, UserSession auditor, UUID snapshotId) throws Exception {
        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("snapshotId", snapshotId, "auditorId", auditor.userId()))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/review")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("decision", "APPROVED", "findings", "M12 E2E verified"))))
                .andExpect(status().isCreated());
    }

    private void assertLedgerBalance(CustomerSession cust, long expectedBalance) throws Exception {
        mockMvc.perform(get("/api/v1/ledger/accounts/" + cust.accountId() + "/balance")
                        .header("Authorization", "Bearer " + cust.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balanceMinor").value(expectedBalance));
    }

    private void deposit(CustomerSession cust, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + cust.token())
                        .header("Idempotency-Key", "m12-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", cust.accountId(), "amountMinor", amountMinor, "currency", "INR"))))
                .andExpect(status().isCreated());
    }

    private void withdraw(CustomerSession cust, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/withdraw")
                        .header("Authorization", "Bearer " + cust.token())
                        .header("Idempotency-Key", "m12-wd-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("accountId", cust.accountId(), "amountMinor", amountMinor, "currency", "INR"))))
                .andExpect(status().isCreated());
    }

    private void transfer(CustomerSession from, String toNumber, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/transfer")
                        .header("Authorization", "Bearer " + from.token())
                        .header("Idempotency-Key", "m12-tx-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceAccountId", from.accountId(),
                                "destinationAccountNumber", toNumber,
                                "amountMinor", amountMinor,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());
    }

    private CustomerSession registerAndCreateAccount(String name, String email) throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", name, "email", email, "password", "SecurePass123!"))))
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
        JsonNode accNode = objectMapper.readTree(acc.getResponse().getContentAsString()).path("data");
        return new CustomerSession(userId, token, UUID.fromString(accNode.path("id").asText()), accNode.path("accountNumber").asText());
    }

    private UserSession createUserAndLogin(String name, String email, Role role) throws Exception {
        User user = userRepository.save(new User(name, email, passwordEncoder.encode("PrivilegedPass123!"), role));
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "PrivilegedPass123!"))))
                .andExpect(status().isOk())
                .andReturn();
        return new UserSession(user.getId(), objectMapper.readTree(login.getResponse().getContentAsString()).path("data").path("accessToken").asText());
    }

    private record CustomerSession(UUID userId, String token, UUID accountId, String accountNumber) {
    }

    private record UserSession(UUID userId, String token) {
    }
}
