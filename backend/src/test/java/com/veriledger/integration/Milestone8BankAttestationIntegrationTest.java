package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.attestation.entity.AttestationStatus;
import com.veriledger.attestation.repository.BankAttestationRepository;
import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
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
import java.util.Base64;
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
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m8_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
class Milestone8BankAttestationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private BankAttestationRepository attestationRepository;

    @Autowired
    private AuditService auditService;

    @Test
    void bankAttestationLifecycleSignatureValidationAndRejectionControls() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice B8", "alice.b8@veriledger.test");
        deposit(alice, 500_000L);

        UserSession admin = createUserAndLogin("Admin B8", "admin.b8@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor B8", "auditor.b8@veriledger.test", Role.AUDITOR);

        // Generate snapshot -> RECONCILED (not yet approved)
        UUID snapshotId = generateSnapshot(admin.token());

        // Generate Ed25519 keypair and register active trusted public key
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair bankKeyPair = kpg.generateKeyPair();
        String pubBase64 = Base64.getEncoder().encodeToString(bankKeyPair.getPublic().getEncoded());
        String keyId = "bank-key-" + UUID.randomUUID().toString().substring(0, 8);

        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "keyId", keyId,
                                "publicKeyBase64", pubBase64,
                                "validFrom", Instant.now().minus(1, ChronoUnit.DAYS),
                                "validUntil", Instant.now().plus(30, ChronoUnit.DAYS)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.keyId").value(keyId));

        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant expiresAt = now.plus(1, ChronoUnit.HOURS);

        // 1. Unapproved snapshot must reject attestation (and AUDITOR cannot submit -> 403)
        String unapprovedSig = sign("Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, bankKeyPair.getPrivate());
        submitAttestation(auditor.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, unapprovedSig)
                .andExpect(status().isForbidden());
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, unapprovedSig)
                .andExpect(status().isUnprocessableEntity());

        // Approve snapshot via auditor workflow
        assignAndApprove(admin.token(), auditor, snapshotId);

        // 2. Tampered asset amount (invalid signature) must be rejected and recorded as REJECTED
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 999_999_999L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, unapprovedSig)
                .andExpect(status().isUnprocessableEntity());
        assertThat(attestationRepository.findAllBySnapshotIdOrderByVerifiedAtDesc(snapshotId))
                .anySatisfy(a -> assertThat(a.getStatus()).isEqualTo(AttestationStatus.REJECTED));

        // 3. Unavailable assets rejected
        String unavailSig = sign("Demo Bank", snapshotId, 600_000L, "INR", false,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, bankKeyPair.getPrivate());
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", false,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, unavailSig)
                .andExpect(status().isUnprocessableEntity());

        // 4. Expired attestation rejected
        Instant pastExp = now.minus(5, ChronoUnit.MINUTES);
        String expiredSig = sign("Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now.minus(10, ChronoUnit.MINUTES), pastExp, keyId, bankKeyPair.getPrivate());
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now.minus(10, ChronoUnit.MINUTES), pastExp, keyId, expiredSig)
                .andExpect(status().isUnprocessableEntity());

        // 5. Wrong account scope rejected
        String wrongScopeSig = sign("Demo Bank", snapshotId, 600_000L, "INR", true,
                "CORPORATE_OPERATING_ACCOUNT", now, expiresAt, keyId, bankKeyPair.getPrivate());
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "CORPORATE_OPERATING_ACCOUNT", now, expiresAt, keyId, wrongScopeSig)
                .andExpect(status().isUnprocessableEntity());

        // 6. Valid Ed25519 attestation accepted and bound to approved snapshot
        String validSig = sign("Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, bankKeyPair.getPrivate());
        MvcResult acceptedRes = submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, validSig)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.assetAmountMinor").value(600_000L))
                .andExpect(jsonPath("$.data.attestationDigest").isNotEmpty())
                .andReturn();

        UUID attestationId = UUID.fromString(
                objectMapper.readTree(acceptedRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        mockMvc.perform(get("/api/v1/attestations/snapshot/" + snapshotId + "/active")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(attestationId.toString()));

        // 7. Revoke attestation (ADMIN only) and verify it cannot be reused
        mockMvc.perform(post("/api/v1/attestations/" + attestationId + "/revoke")
                        .param("reason", "Superseded bank statement")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/attestations/" + attestationId + "/revoke")
                        .param("reason", "Superseded bank statement")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVOKED"));

        submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, keyId, validSig)
                .andExpect(status().isUnprocessableEntity());

        // 8. Expired key and revoked key rejected
        KeyPair expiredKeyPair = kpg.generateKeyPair();
        String expiredKeyId = "expired-key-" + UUID.randomUUID().toString().substring(0, 6);
        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "keyId", expiredKeyId,
                                "publicKeyBase64", Base64.getEncoder().encodeToString(expiredKeyPair.getPublic().getEncoded()),
                                "validFrom", Instant.now().minus(10, ChronoUnit.DAYS),
                                "validUntil", Instant.now().minus(1, ChronoUnit.DAYS)
                        ))))
                .andExpect(status().isCreated());

        String expKeySig = sign("Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, expiredKeyId, expiredKeyPair.getPrivate());
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 600_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now, expiresAt, expiredKeyId, expKeySig)
                .andExpect(status().isUnprocessableEntity());

        // Revoke active key and verify subsequent signing fails
        mockMvc.perform(post("/api/v1/attestations/keys/" + keyId + "/revoke")
                        .param("reason", "Key compromised")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revoked").value(true));

        Instant now2 = now.plusSeconds(1);
        String afterRevokeSig = sign("Demo Bank", snapshotId, 650_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now2, expiresAt, keyId, bankKeyPair.getPrivate());
        submitAttestation(admin.token(), "Demo Bank", snapshotId, 650_000L, "INR", true,
                "POOLED_CUSTOMER_TRUST_INR", now2, expiresAt, keyId, afterRevokeSig)
                .andExpect(status().isUnprocessableEntity());

        assertThat(auditService.verifyHashChain().valid()).isTrue();
    }

    private org.springframework.test.web.servlet.ResultActions submitAttestation(
            String token,
            String institution,
            UUID snapshotId,
            long assetAmountMinor,
            String currency,
            boolean available,
            String accountScope,
            Instant issuedAt,
            Instant expiresAt,
            String keyId,
            String signature) throws Exception {
        return mockMvc.perform(post("/api/v1/attestations")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "institution", institution,
                        "snapshotId", snapshotId,
                        "assetAmountMinor", assetAmountMinor,
                        "currency", currency,
                        "available", available,
                        "accountScope", accountScope,
                        "issuedAt", issuedAt,
                        "expiresAt", expiresAt,
                        "keyId", keyId,
                        "signature", signature
                ))));
    }

    private String sign(
            String institution,
            UUID snapshotId,
            long assetAmountMinor,
            String currency,
            boolean available,
            String accountScope,
            Instant issuedAt,
            Instant expiresAt,
            String keyId,
            PrivateKey privateKey) throws Exception {
        String canonical = Ed25519AttestationCrypto.canonicalPayload(
                institution, snapshotId, assetAmountMinor, currency,
                available, accountScope, issuedAt, expiresAt, keyId
        );
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(privateKey);
        s.update(canonical.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign());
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
                                "findings", "Verified for bank attestation"
                        ))))
                .andExpect(status().isCreated());
    }

    private void deposit(CustomerSession customer, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "m8-dep-" + UUID.randomUUID())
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
