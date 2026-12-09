package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.account.entity.Account;
import com.veriledger.account.entity.AccountStatus;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxEventRepository;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.snapshot.entity.SnapshotStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import com.veriledger.snapshot.service.SnapshotService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
        "spring.datasource.url=jdbc:h2:mem:veriledger_m6_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
class Milestone6SnapshotIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private FinancialSnapshotRepository snapshotRepository;

    @Autowired
    private SnapshotService snapshotService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private AuditService auditService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void snapshotLifecycleWatermarkImmutabilityCompletenessAndRbacWorkEndToEnd() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice S6", "alice.s6@veriledger.test");
        CustomerSession bob = registerAndCreateAccount("Bob S6", "bob.s6@veriledger.test");
        CustomerSession closedUser = registerAndCreateAccount("Closed S6", "closed.s6@veriledger.test");
        String adminToken = createUserAndLogin("Admin S6", "admin.s6@veriledger.test", Role.ADMIN);
        String auditorToken = createUserAndLogin("Auditor S6", "auditor.s6@veriledger.test", Role.AUDITOR);

        // Close third user's zero-balance account -> should be cleanly excluded from snapshot
        Account closedAcc = accountRepository.findById(closedUser.accountId()).orElseThrow();
        closedAcc.setStatus(AccountStatus.CLOSED);
        accountRepository.save(closedAcc);

        // Alice deposits ₹10,000; Bob deposits ₹20,000; Alice transfers ₹2,000 to Bob
        deposit(alice, 1_000_000L);
        deposit(bob, 2_000_000L);
        transfer(alice, bob.accountNumber(), 200_000L);

        // Freeze Bob's account -> frozen positive-balance account must still be included in liabilities
        Account bobAcc = accountRepository.findById(bob.accountId()).orElseThrow();
        bobAcc.setStatus(AccountStatus.FROZEN);
        accountRepository.save(bobAcc);

        // 1. Customer & Auditor cannot trigger snapshot generation; Admin can
        mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());

        MvcResult snapRes = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\",\"reason\":\"End-of-day cutoff snapshot\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.reconciliationPassed").value(true))
                .andExpect(jsonPath("$.data.accountCount").value(2))
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(3_000_000L))
                .andExpect(jsonPath("$.data.totalBankAssetsMinor").value(3_000_000L))
                .andExpect(jsonPath("$.data.populationEvidence.populationComplete").value(true))
                .andExpect(jsonPath("$.data.populationEvidence.activeAccountsCount").value(1))
                .andExpect(jsonPath("$.data.populationEvidence.frozenAccountsCount").value(1))
                .andExpect(jsonPath("$.data.populationEvidence.closedAccountsCount").value(1))
                .andExpect(jsonPath("$.data.populationEvidence.debitsEqualCreditsAtWatermark").value(true))
                .andExpect(jsonPath("$.data.populationEvidence.liabilitiesMatchLedgerAtWatermark").value(true))
                .andReturn();

        JsonNode snapJson = objectMapper.readTree(snapRes.getResponse().getContentAsString()).path("data");
        UUID snapshotId = UUID.fromString(snapJson.path("id").asText());
        long firstWatermark = snapJson.path("ledgerWatermark").asLong();
        assertThat(firstWatermark).isPositive();

        // Outbox & audit events recorded atomically for snapshot
        assertThat(outboxEventRepository.findAllByAggregateIdOrderByCreatedAtAsc(snapshotId))
                .extracting("topic")
                .containsExactlyInAnyOrder(KafkaTopics.SNAPSHOT_EVENTS, KafkaTopics.RECONCILIATION_EVENTS);
        assertThat(auditEventRepository.findAllByEntityTypeAndEntityIdOrderBySequenceNumberAsc("SNAPSHOT", snapshotId))
                .hasSize(1);

        // 2. Unassigned auditor cannot inspect snapshot (403); admin inspects full balances (2);
        //    once assigned, auditor sees snapshot + completeness with individual balances redacted (0)
        mockMvc.perform(get("/api/v1/snapshots/" + snapshotId)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/snapshots/" + snapshotId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balances.length()").value(2));

        mockMvc.perform(get("/api/v1/snapshots/" + snapshotId + "/completeness")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.populationComplete").value(true));

        UUID auditorId = userRepository.findByEmailIgnoreCase("auditor.s6@veriledger.test").orElseThrow().getId();
        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "auditorId", auditorId
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/snapshots/" + snapshotId)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balances.length()").value(0));

        mockMvc.perform(get("/api/v1/snapshots/" + snapshotId + "/completeness")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.populationComplete").value(true));

        // 3. Subsequent deposit after cutoff does NOT alter the earlier snapshot
        deposit(alice, 500_000L);
        mockMvc.perform(get("/api/v1/snapshots/" + snapshotId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(3_000_000L))
                .andExpect(jsonPath("$.data.ledgerWatermark").value(firstWatermark));

        // 4. Snapshot immutability: application service and DB triggers reject UPDATE/DELETE
        assertThatThrownBy(() -> snapshotService.rejectSnapshotUpdate(snapshotId))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> snapshotService.rejectSnapshotDeletion(snapshotId))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE financial_snapshots SET total_liabilities_minor = 1 WHERE id = ?", snapshotId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM snapshot_balances WHERE snapshot_id = ?", snapshotId))
                .isInstanceOf(DataAccessException.class);

        // 5. Generate superseding snapshot -> preserves original and advances watermark
        mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currency", "INR",
                                "supersedesSnapshotId", snapshotId,
                                "reason", "Post-deposit updated snapshot"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.supersedesSnapshotId").value(snapshotId.toString()))
                .andExpect(jsonPath("$.data.totalLiabilitiesMinor").value(3_500_000L));

        assertThat(snapshotRepository.findById(snapshotId)).get()
                .satisfies(s -> assertThat(s.getStatus()).isEqualTo(SnapshotStatus.COMPLETED));

        // 6. Account missing ledger mapping causes FAILED snapshot with explicit discrepancy
        User missingMappingUser = userRepository.save(new User(
                "Unmapped User", "unmapped.s6@veriledger.test", passwordEncoder.encode("Pass123!"), Role.CUSTOMER));
        accountRepository.save(new Account(missingMappingUser, "VL999999999999", "INR", AccountStatus.ACTIVE));

        mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\",\"reason\":\"Completeness failure detection\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.reconciliationPassed").value(false))
                .andExpect(jsonPath("$.data.populationEvidence.populationComplete").value(false))
                .andExpect(jsonPath("$.data.populationEvidence.missingLedgerMappingAccountIds.length()").value(1));

        // Audit hash chain remains completely valid across all snapshot events
        assertThat(auditService.verifyHashChain().valid()).isTrue();
    }

    private void deposit(CustomerSession customer, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "s6-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", customer.accountId(),
                                "amountMinor", amountMinor,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());
    }

    private void transfer(CustomerSession from, String toAccountNumber, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/transfer")
                        .header("Authorization", "Bearer " + from.token())
                        .header("Idempotency-Key", "s6-tr-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sourceAccountId", from.accountId(),
                                "destinationAccountNumber", toAccountNumber,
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

        JsonNode accJson = objectMapper.readTree(acc.getResponse().getContentAsString());
        UUID accountId = UUID.fromString(accJson.path("data").path("id").asText());
        String accountNumber = accJson.path("data").path("accountNumber").asText();
        return new CustomerSession(userId, token, accountId, accountNumber);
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

    private record CustomerSession(UUID userId, String token, UUID accountId, String accountNumber) {
    }
}
