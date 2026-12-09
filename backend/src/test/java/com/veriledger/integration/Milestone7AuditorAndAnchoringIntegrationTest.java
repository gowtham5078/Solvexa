package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.anchoring.dto.AnchorVerificationResponse;
import com.veriledger.anchoring.service.AnchoringService;
import com.veriledger.audit.entity.AuditEvent;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.audit.service.AuditServiceImpl;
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
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m7_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class Milestone7AuditorAndAnchoringIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private AnchoringService anchoringService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void fullAuditorWorkflowApprovalProofEligibilityAndMerkleAnchoring() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice A7", "alice.a7@veriledger.test");
        deposit(alice, 500_000L);

        UserSession admin = createUserAndLogin("Admin A7", "admin.a7@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor A7", "auditor.a7@veriledger.test", Role.AUDITOR);
        UserSession otherAuditor = createUserAndLogin("Other Auditor", "other.auditor.a7@veriledger.test", Role.AUDITOR);

        // Auditor is forbidden from mutating financial records (transactions / accounts / reversals)
        mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + auditor.token())
                        .header("Idempotency-Key", "aud-forbid-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 100_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isForbidden());

        // Generate snapshot -> reviewStatus = RECONCILED
        MvcResult snapRes = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\",\"reason\":\"Milestone 7 audit cycle\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reviewStatus").value("RECONCILED"))
                .andReturn();
        UUID snapshotId = UUID.fromString(
                objectMapper.readTree(snapRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        // Cannot anchor Merkle root before auditor approval
        String merkleRoot = "a".repeat(64);
        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", merkleRoot
                        ))))
                .andExpect(status().isUnprocessableEntity());

        // Assign auditor -> reviewStatus = UNDER_EXTERNAL_REVIEW
        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "auditorId", auditor.userId()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.snapshotReviewStatus").value("UNDER_EXTERNAL_REVIEW"));

        // Unassigned auditor cannot view or review
        mockMvc.perform(get("/api/v1/auditor/snapshots/" + snapshotId)
                        .header("Authorization", "Bearer " + otherAuditor.token()))
                .andExpect(status().isForbidden());

        // Assigned auditor inspects baseline evidence (3 auto-attached) and attaches bank statement evidence
        mockMvc.perform(get("/api/v1/auditor/snapshots/" + snapshotId + "/evidence")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/evidence")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "evidenceType", "BANK_STATEMENTS",
                                "evidenceReference", "DEMO-BANK-STMT-2026-12-06",
                                "summary", "Pooled cash balance matches 500,000 paise"
                        ))))
                .andExpect(status().isCreated());

        // Auditor approves snapshot -> reviewStatus = APPROVED
        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/review")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "decision", "APPROVED",
                                "findings", "Population completeness and bank evidence verified"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.decision").value("APPROVED"))
                .andExpect(jsonPath("$.data.snapshotReviewStatus").value("APPROVED"));

        // Promote to ELIGIBLE_FOR_PROOF (ADMIN only; AUDITOR is read-only -> 403)
        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/eligible-for-proof")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/eligible-for-proof")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewStatus").value("ELIGIBLE_FOR_PROOF"));

        // Financial fields of snapshot remain immutable even during/after review
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE financial_snapshots SET total_liabilities_minor = 1 WHERE id = ?", snapshotId))
                .isInstanceOf(DataAccessException.class);

        // Build committed Merkle tree, then anchor Merkle root externally (ADMIN only) and verify valid vs forged root
        MvcResult builtTree = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andReturn();
        String committedRoot = objectMapper.readTree(builtTree.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + auditor.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", committedRoot
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", committedRoot
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.merkleRoot").value(committedRoot));

        mockMvc.perform(get("/api/v1/anchors/merkle-roots/" + snapshotId + "/verify")
                        .param("candidateMerkleRoot", committedRoot)
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true));

        // Replaced Merkle root is detected as external anchor mismatch
        String forgedRoot = "f".repeat(64);
        mockMvc.perform(get("/api/v1/anchors/merkle-roots/" + snapshotId + "/verify")
                        .param("candidateMerkleRoot", forgedRoot)
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.message").value(org.hamcrest.Matchers.containsString("mismatch")));
    }

    @Test
    void rejectedSnapshotCannotBecomeEligibleForProof() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice R7", "alice.r7@veriledger.test");
        deposit(alice, 250_000L);
        UserSession admin = createUserAndLogin("Admin R7", "admin.r7@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor R7", "auditor.r7@veriledger.test", Role.AUDITOR);

        MvcResult snapRes = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andReturn();
        UUID snapshotId = UUID.fromString(
                objectMapper.readTree(snapRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + admin.token())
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
                                "decision", "REJECTED",
                                "findings", "Missing customer receipt reconciliation sample"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.snapshotReviewStatus").value("REJECTED"));

        mockMvc.perform(post("/api/v1/auditor/snapshots/" + snapshotId + "/eligible-for-proof")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void externalAuditCheckpointDetectsFullAuditHistoryRewrite() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice C7", "alice.c7@veriledger.test");
        deposit(alice, 100_000L);
        UserSession admin = createUserAndLogin("Admin C7", "admin.c7@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor C7", "auditor.c7@veriledger.test", Role.AUDITOR);

        // Anchor checkpoint in external WORM store (ADMIN only; AUDITOR receives 403)
        mockMvc.perform(post("/api/v1/anchors/audit-checkpoints")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isForbidden());

        MvcResult cpRes = mockMvc.perform(post("/api/v1/anchors/audit-checkpoints")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode cpJson = objectMapper.readTree(cpRes.getResponse().getContentAsString()).path("data");
        UUID checkpointId = UUID.fromString(cpJson.path("id").asText());
        long anchoredSeq = cpJson.path("latestSequence").asLong();

        assertThat(anchoringService.verifyAuditCheckpoint(checkpointId).valid()).isTrue();

        // Simulate a rogue administrator rewriting old audit history AND recomputing the ENTIRE DB hash chain
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_audit_events_immutable");
        jdbcTemplate.update("UPDATE audit_events SET action = 'REWRITTEN_BY_ROGUE_ADMIN' WHERE sequence_number = 1");

        List<AuditEvent> allEvents = auditEventRepository.findAllByOrderBySequenceNumberAsc();
        String prevHash = AuditServiceImpl.GENESIS_HASH;
        for (AuditEvent evt : allEvents) {
            String newHash = AuditServiceImpl.computeEventHash(
                    evt.getId(),
                    evt.getSequenceNumber(),
                    evt.getActorId(),
                    evt.getAction(),
                    evt.getEntityType(),
                    evt.getEntityId(),
                    evt.getEventPayload(),
                    evt.getOccurredAt(),
                    evt.getCorrelationId(),
                    prevHash
            );
            jdbcTemplate.update(
                    "UPDATE audit_events SET previous_hash = ?, event_hash = ? WHERE id = ?",
                    prevHash, newHash, evt.getId()
            );
            prevHash = newHash;
        }
        jdbcTemplate.update("UPDATE audit_chain_head SET latest_hash = ? WHERE id = 1", prevHash);

        // Even though the internal DB hash chain is now self-consistent, the external checkpoint catches the rewrite!
        AnchorVerificationResponse verifyAfterRewrite = anchoringService.verifyAuditCheckpoint(checkpointId);
        assertThat(verifyAfterRewrite.valid()).isFalse();
        assertThat(verifyAfterRewrite.message()).contains("External checkpoint mismatch at sequence " + anchoredSeq);
    }

    private void deposit(CustomerSession customer, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "m7-dep-" + UUID.randomUUID())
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
