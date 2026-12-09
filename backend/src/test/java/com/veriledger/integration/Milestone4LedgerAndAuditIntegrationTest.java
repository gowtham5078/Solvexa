package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.entity.AuditEvent;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.ledger.entity.LedgerEntry;
import com.veriledger.ledger.repository.LedgerEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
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
class Milestone4LedgerAndAuditIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private AuditService auditService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void ledgerBalanceReconciliationReversalAndImmutabilityControlsWorkEndToEnd() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice M4", "alice.m4@veriledger.test");
        CustomerSession bob = registerAndCreateAccount("Bob M4", "bob.m4@veriledger.test");
        String adminToken = createUserAndLogin("Admin M4", "admin.m4@veriledger.test", Role.ADMIN);
        String auditorToken = createUserAndLogin("Auditor M4", "auditor.m4@veriledger.test", Role.AUDITOR);

        // 1. Deposit ₹5,000.00 (500,000 paise) into Alice (erroneous amount to be corrected to ₹4,000.00)
        MvcResult depositRes = mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + alice.token())
                        .header("Idempotency-Key", "m4-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", alice.accountId(),
                                "amountMinor", 500_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID originalDepositId = UUID.fromString(
                objectMapper.readTree(depositRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );

        // 2. Deposit ₹2,000.00 (200,000 paise) into Bob
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + bob.token())
                        .header("Idempotency-Key", "m4-dep-bob-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", bob.accountId(),
                                "amountMinor", 200_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());

        // 3. Reject a withdrawal exceeding Bob's balance and confirm WITHDRAWAL_REJECTED audit event is logged
        mockMvc.perform(post("/api/v1/transactions/withdraw")
                        .header("Authorization", "Bearer " + bob.token())
                        .header("Idempotency-Key", "m4-wd-fail-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", bob.accountId(),
                                "amountMinor", 999_999L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isUnprocessableEntity());

        assertThat(auditEventRepository.findAllByOrderBySequenceNumberAsc())
                .anySatisfy(evt -> {
                    assertThat(evt.getAction()).isEqualTo("WITHDRAWAL_REJECTED");
                    assertThat(evt.getEntityId()).isEqualTo(bob.accountId());
                });

        // 4. Reverse Alice's ₹5,000 deposit and post corrected ₹4,000 deposit (Step 4.4)
        String reversalKey = "m4-rev-" + UUID.randomUUID();
        MvcResult reversalRes = mockMvc.perform(post("/api/v1/admin/ledger/reversals")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", reversalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "originalTransactionId", originalDepositId,
                                "reason", "Customer was credited 5000 instead of 4000",
                                "correctedAmountMinor", 400_000L
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.originalTransaction.id").value(originalDepositId.toString()))
                .andExpect(jsonPath("$.data.reversalTransaction.transactionType").value("REVERSAL"))
                .andExpect(jsonPath("$.data.reversalTransaction.reversedTransactionId").value(originalDepositId.toString()))
                .andExpect(jsonPath("$.data.correctedTransaction.amountMinor").value(400_000L))
                .andExpect(jsonPath("$.data.correctedTransaction.correctedFromTransactionId").value(originalDepositId.toString()))
                .andReturn();

        JsonNode revJson = objectMapper.readTree(reversalRes.getResponse().getContentAsString());
        assertThat(revJson.path("data").path("reversalTransaction").path("amountMinor").asLong()).isEqualTo(500_000L);

        // Idempotent replay with same reversal key returns both reversal and corrected transactions
        mockMvc.perform(post("/api/v1/admin/ledger/reversals")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", reversalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "originalTransactionId", originalDepositId,
                                "reason", "Customer was credited 5000 instead of 4000",
                                "correctedAmountMinor", 400_000L
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reversalTransaction.idempotentReplay").value(true))
                .andExpect(jsonPath("$.data.correctedTransaction.amountMinor").value(400_000L));

        // Reversing the same transaction a second time with a different key must fail with 409 Conflict
        mockMvc.perform(post("/api/v1/admin/ledger/reversals")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", "m4-rev-dup-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "originalTransactionId", originalDepositId,
                                "reason", "Duplicate reversal attempt"
                        ))))
                .andExpect(status().isConflict());

        // 5. Verify Alice's ledger-derived balance is ₹4,000.00 (400,000 paise) and ledger entries endpoint works
        mockMvc.perform(get("/api/v1/ledger/accounts/" + alice.accountId() + "/balance")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCreditsMinor").value(900_000L))
                .andExpect(jsonPath("$.data.totalDebitsMinor").value(500_000L))
                .andExpect(jsonPath("$.data.balanceMinor").value(400_000L));

        mockMvc.perform(get("/api/v1/ledger/transactions/" + originalDepositId + "/entries")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/v1/ledger/transactions/" + originalDepositId + "/entries")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());

        // Bob cannot inspect Alice's ledger balance
        mockMvc.perform(get("/api/v1/ledger/accounts/" + alice.accountId() + "/balance")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());

        // 6. Verify admin ledger reconciliation endpoint
        mockMvc.perform(get("/api/v1/admin/ledger/reconcile?currency=INR")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.debitsEqualCredits").value(true))
                .andExpect(jsonPath("$.data.liabilitiesConsistent").value(true))
                .andExpect(jsonPath("$.data.solvent").value(true));

        // 7. Database-level immutability triggers reject UPDATE and DELETE on posted ledger_entries and audit_events
        List<LedgerEntry> entries = ledgerEntryRepository.findAllByTransactionIdOrderByCreatedAtAsc(originalDepositId);
        assertThat(entries).hasSize(2);
        UUID entryId = entries.getFirst().getId();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE ledger_entries SET amount_minor = 12345 WHERE id = ?", entryId))
                .isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM ledger_entries WHERE id = ?", entryId))
                .isInstanceOf(DataAccessException.class);

        List<AuditEvent> events = auditEventRepository.findAllByOrderBySequenceNumberAsc();
        assertThat(events).isNotEmpty();
        UUID auditId = events.getFirst().getId();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE audit_events SET action = 'TAMPERED' WHERE id = ?", auditId))
                .isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM audit_events WHERE id = ?", auditId))
                .isInstanceOf(DataAccessException.class);

        // 8. Audit hash-chain verification succeeds for ADMIN and AUDITOR, forbidden for CUSTOMER
        mockMvc.perform(get("/api/v1/audit/verify")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true));

        mockMvc.perform(get("/api/v1/audit/verify")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isForbidden());

        AuditChainVerificationResponse verification = auditService.verifyHashChain();
        assertThat(verification.valid()).isTrue();
        assertThat(verification.checkedEvents()).isGreaterThanOrEqualTo(5L);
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

    private String createUserAndLogin(String name, String email, Role role) throws Exception {
        userRepository.save(new User(name, email, passwordEncoder.encode("PrivilegedPass123!"), role));
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "PrivilegedPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(login.getResponse().getContentAsString()).path("data").path("accessToken").asText();
    }

    private record CustomerSession(UUID userId, String token, UUID accountId) {
    }
}
