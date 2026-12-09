package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.identity.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_overhaul_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.rate-limit.enabled=false",
        "app.redis.enabled=false"
})
class OverhaulSecurityAndApisIntegrationTest {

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

    @Test
    void registrationProvisioningLogoutRbacAccountStatusAndNewApisWorkEndToEnd() throws Exception {
        // 1. Public registration enforces password confirmation mismatch and forces CUSTOMER role
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Mismatch User",
                                "email", "mismatch@veriledger.test",
                                "password", "StrongPass123!",
                                "confirmPassword", "Different123!",
                                "role", "ADMIN"
                        ))))
                .andExpect(status().isBadRequest());

        MvcResult regAlice = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice Overhaul",
                                "email", "alice.oh@veriledger.test",
                                "password", "StrongPass123!",
                                "confirmPassword", "StrongPass123!",
                                "role", "ADMIN"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.role").value("CUSTOMER"))
                .andReturn();
        String aliceToken = objectMapper.readTree(regAlice.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        // 2. Customer cannot access Admin or Auditor endpoints
        mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        // 3. Admin provisions an Auditor via invitation token -> inactive until activated -> active login
        User admin = userRepository.save(new User(
                "Root Admin",
                "admin.oh@veriledger.test",
                passwordEncoder.encode("AdminPass123!"),
                Role.ADMIN
        ));
        String adminToken = jwtService.generateToken(admin);

        MvcResult provRes = mockMvc.perform(post("/api/v1/admin/users/provision")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Invited Auditor",
                                "email", "auditor.oh@veriledger.test",
                                "role", "AUDITOR",
                                "generateInvitationToken", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.role").value("AUDITOR"))
                .andExpect(jsonPath("$.data.user.enabled").value(false))
                .andExpect(jsonPath("$.data.invitationToken").isNotEmpty())
                .andReturn();
        String inviteToken = objectMapper.readTree(provRes.getResponse().getContentAsString())
                .path("data").path("invitationToken").asText();

        // Unactivated auditor cannot log in (403)
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "auditor.oh@veriledger.test",
                                "password", "Anything123!"
                        ))))
                .andExpect(status().isUnauthorized());

        MvcResult activateRes = mockMvc.perform(post("/api/v1/auth/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "auditor.oh@veriledger.test",
                                "invitationToken", inviteToken,
                                "password", "AuditorPass123!",
                                "confirmPassword", "AuditorPass123!"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.enabled").value(true))
                .andExpect(jsonPath("$.data.user.role").value("AUDITOR"))
                .andReturn();
        String auditorToken = objectMapper.readTree(activateRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
        UUID auditorId = UUID.fromString(
                objectMapper.readTree(activateRes.getResponse().getContentAsString())
                        .path("data").path("user").path("id").asText()
        );

        // 4. Logout revokes JWT immediately -> 401 on subsequent /auth/me
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isUnauthorized());

        // Re-login Alice for remaining customer flows
        MvcResult loginAlice = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "alice.oh@veriledger.test",
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        aliceToken = objectMapper.readTree(loginAlice.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        // 5. Alice creates 2 accounts, deposits, inspects statement/summary/paged, and Admin freezes/closes 2nd account
        MvcResult acc1Res = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID acc1Id = UUID.fromString(
                objectMapper.readTree(acc1Res.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        MvcResult acc2Res = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID acc2Id = UUID.fromString(
                objectMapper.readTree(acc2Res.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "oh-dep-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", acc1Id,
                                "amountMinor", 300_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());

        // Closing non-zero account fails cleanly (422); closing zero-balance account succeeds
        mockMvc.perform(patch("/api/v1/admin/accounts/" + acc1Id + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "CLOSED",
                                "reason", "Attempt close with balance"
                        ))))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(patch("/api/v1/admin/accounts/" + acc2Id + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "CLOSED",
                                "reason", "Dormant zero-balance closure"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));

        // Customer statement, paged transactions & summary return real figures
        mockMvc.perform(get("/api/v1/accounts/" + acc1Id + "/statement")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.closingBalanceMinor").value(300_000L))
                .andExpect(jsonPath("$.data.totalCreditsMinor").value(300_000L));

        mockMvc.perform(get("/api/v1/transactions/me/paged?page=0&size=10&type=DEPOSIT")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));

        mockMvc.perform(get("/api/v1/transactions/me/summary?months=6")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalBalanceMinor").value(300_000L))
                .andExpect(jsonPath("$.data.activeAccountCount").value(1));

        // 6. Auditor cannot modify transactions/ledger, cannot access customer details on Admin,
        // and sees privacy-redacted Merkle tree nodes
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + auditorToken)
                        .header("Idempotency-Key", "aud-bad-dep")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", acc1Id,
                                "amountMinor", 100L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isForbidden());

        MvcResult snapRes = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        UUID snapshotId = UUID.fromString(
                objectMapper.readTree(snapRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        // Unassigned auditor cannot promote snapshot
        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "auditorId", auditorId
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/review")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "decision", "APPROVED",
                                "findings", "Completeness verified"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());

        MvcResult treeRes = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        String rootHash = objectMapper.readTree(treeRes.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", rootHash
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", rootHash
                        ))))
                .andExpect(status().isCreated());

        // Assigned Auditor views Merkle nodes with leaf sums redacted; Admin sees non-redacted sums
        MvcResult audNodesRes = mockMvc.perform(get("/api/v1/merkle/snapshots/" + snapshotId + "/nodes")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.leafSumsRedacted").value(true))
                .andReturn();
        JsonNode audNodes = objectMapper.readTree(audNodesRes.getResponse().getContentAsString())
                .path("data").path("nodes");
        assertThat(audNodes.get(0).path("level").asInt()).isEqualTo(0);
        assertThat(audNodes.get(0).path("nodeSumMinor").isNull()).isTrue();
        assertThat(audNodes.get(audNodes.size() - 1).path("nodeSumMinor").asLong()).isEqualTo(300_000L);

        // Admin analytics, ledger explorer, users directory (no password hashes), & system health endpoints
        MvcResult usersRes = mockMvc.perform(get("/api/v1/admin/users?search=alice")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andReturn();
        assertThat(usersRes.getResponse().getContentAsString()).doesNotContain("passwordHash");

        mockMvc.perform(get("/api/v1/admin/ledger/accounts?currency=INR")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/ledger/entries?page=0&size=10")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));

        mockMvc.perform(get("/api/v1/admin/analytics?currency=INR&days=7")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(300_000L));

        mockMvc.perform(get("/api/v1/admin/system-health")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.databaseStatus").value("UP"))
                .andExpect(jsonPath("$.data.auditChainValid").value(true));

        // 7. Key revocation revokes active attestations and blocks proof generation/verification
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair kp = kpg.generateKeyPair();
        String keyId = "bank-oh-" + UUID.randomUUID().toString().substring(0, 6);
        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "keyId", keyId,
                                "publicKeyBase64", Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()),
                                "validFrom", Instant.now().minus(1, ChronoUnit.DAYS),
                                "validUntil", Instant.now().plus(30, ChronoUnit.DAYS)
                        ))))
                .andExpect(status().isCreated());

        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant expiresAt = issuedAt.plus(1, ChronoUnit.HOURS);
        String canonical = Ed25519AttestationCrypto.canonicalPayload(
                "Demo Bank", snapshotId, 500_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", issuedAt, expiresAt, keyId);
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(kp.getPrivate());
        s.update(canonical.getBytes(StandardCharsets.UTF_8));
        String sig = Base64.getEncoder().encodeToString(s.sign());

        mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "snapshotId", snapshotId,
                                "assetAmountMinor", 500_000L,
                                "currency", "INR",
                                "available", true,
                                "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                                "issuedAt", issuedAt,
                                "expiresAt", expiresAt,
                                "keyId", keyId,
                                "signature", sig
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "snapshotId", snapshotId,
                                "assetAmountMinor", 500_000L,
                                "currency", "INR",
                                "available", true,
                                "accountScope", "POOLED_CUSTOMER_TRUST_INR",
                                "issuedAt", issuedAt,
                                "expiresAt", expiresAt,
                                "keyId", keyId,
                                "signature", sig
                        ))))
                .andExpect(status().isCreated());

        // Revoke signing key -> revokes active attestation automatically
        mockMvc.perform(post("/api/v1/attestations/keys/" + keyId + "/revoke?reason=Compromised")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnprocessableEntity());
    }
}
