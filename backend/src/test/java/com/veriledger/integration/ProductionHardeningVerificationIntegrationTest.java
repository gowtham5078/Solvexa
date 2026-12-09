package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.account.service.AccountService;
import com.veriledger.audit.repository.AuditEventRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.identity.security.JwtService;
import com.veriledger.ledger.service.LedgerService;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
        "spring.datasource.url=jdbc:h2:mem:veriledger_prod_hardening;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.rate-limit.enabled=false",
        "app.redis.enabled=false"
})
class ProductionHardeningVerificationIntegrationTest {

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
    private AuditService auditService;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private LedgerService ledgerService;

    @Test
    void mustChangePasswordEnforcedWeakPasswordRejectedAndLogoutBumpsTokenVersion() throws Exception {
        // 1. Weak password rejected on public registration
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Weak User",
                                "email", "weak@solvexa.test",
                                "password", "weakpassword123",
                                "confirmPassword", "weakpassword123"
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Staff user with mustChangePassword=true blocked from business APIs (403), allowed /me and /change-password
        User staff = new User(
                "Temp Staff",
                "temp.staff@solvexa.test",
                passwordEncoder.encode("TempPass123!"),
                Role.AUDITOR,
                true,
                true,
                null
        );
        staff = userRepository.save(staff);
        String tempJwt = jwtService.generateToken(staff);

        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + tempJwt))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + tempJwt))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/change-password")
                        .header("Authorization", "Bearer " + tempJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", "TempPass123!",
                                "newPassword", "RotatedStaffPass99!",
                                "confirmPassword", "RotatedStaffPass99!"
                        ))))
                .andExpect(status().isOk());

        // Old token invalidated immediately by tokenVersion increment
        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + tempJwt))
                .andExpect(status().isUnauthorized());

        // Login with new password succeeds and grants access
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "temp.staff@solvexa.test",
                                "password", "RotatedStaffPass99!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String freshJwt = objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + freshJwt))
                .andExpect(status().isOk());

        // 3. Logout bumps tokenVersion and records USER_LOGOUT audit event
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + freshJwt))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + freshJwt))
                .andExpect(status().isUnauthorized());

        assertThat(auditEventRepository.findAllByOrderBySequenceNumberDesc())
                .anySatisfy(ev -> assertThat(ev.getAction()).isEqualTo("USER_LOGOUT"));
    }

    @Test
    void concurrentWithdrawalsPreservePositiveBalanceAndGlobalDoubleEntryInvariant() throws Exception {
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Concurrent User",
                                "email", "conc." + UUID.randomUUID() + "@solvexa.test",
                                "password", "StrongPass123!",
                                "confirmPassword", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode regData = objectMapper.readTree(regRes.getResponse().getContentAsString()).path("data");
        String token = regData.path("accessToken").asText();
        UUID userId = UUID.fromString(regData.path("user").path("id").asText());

        MvcResult accRes = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currency\":\"INR\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID accountId = UUID.fromString(objectMapper.readTree(accRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

        // Fund 10,000 minor units
        MvcResult depRes = mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "conc-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", accountId,
                                "amountMinor", 10_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID depositTxId = UUID.fromString(objectMapper.readTree(depRes.getResponse().getContentAsString())
                .path("data").path("id").asText());

        // 5 concurrent withdrawals of 5,000 minor units -> at most 2 succeed
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            Callable<Integer> task = () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/transactions/withdraw")
                                .header("Authorization", "Bearer " + token)
                                .header("Idempotency-Key", "conc-wd-" + idx + "-" + UUID.randomUUID())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "accountId", accountId,
                                        "amountMinor", 5_000L,
                                        "currency", "INR"
                                ))))
                        .andReturn().getResponse().getStatus();
            };
            futures.add(pool.submit(task));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        int succeeded = 0;
        for (Future<Integer> f : futures) {
            if (f.get(15, TimeUnit.SECONDS) == 201) {
                succeeded++;
            }
        }
        pool.shutdownNow();

        assertThat(succeeded).isBetween(1, 2);
        long finalBalance = ledgerService.getAccountBalance(accountId, userId, Role.CUSTOMER).balanceMinor();
        assertThat(finalBalance).isGreaterThanOrEqualTo(0L);
        assertThat(finalBalance).isEqualTo(10_000L - succeeded * 5_000L);
        assertThat(ledgerService.reconcile("INR").debitsEqualCredits()).isTrue();

        // Also test reversal idempotency & correctedAmount conflict protection
        User admin = userRepository.save(new User(
                "Reversal Admin",
                "rev.admin." + UUID.randomUUID() + "@solvexa.test",
                passwordEncoder.encode("StrongPass123!"),
                Role.ADMIN
        ));
        String adminToken = jwtService.generateToken(admin);

        // Top-up before testing reversal so net balance remains non-negative after reversing 10,000
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "conc-topup-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", accountId,
                                "amountMinor", 20_000L,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());

        String revKey = "rev-idem-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/admin/ledger/reversals")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", revKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "originalTransactionId", depositTxId,
                                "reason", "Audit correction",
                                "correctedAmountMinor", 9_000L
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reversalTransaction.idempotentReplay").value(false));

        // Exact replay succeeds
        mockMvc.perform(post("/api/v1/admin/ledger/reversals")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", revKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "originalTransactionId", depositTxId,
                                "reason", "Audit correction",
                                "correctedAmountMinor", 9_000L
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reversalTransaction.idempotentReplay").value(true));

        // Same key with mismatched correctedAmountMinor returns 409 CONFLICT
        mockMvc.perform(post("/api/v1/admin/ledger/reversals")
                        .header("Authorization", "Bearer " + adminToken)
                        .header("Idempotency-Key", revKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "originalTransactionId", depositTxId,
                                "reason", "Audit correction",
                                "correctedAmountMinor", 8_000L
                        ))))
                .andExpect(status().isConflict());

        assertThat(auditService.verifyHashChain().valid()).isTrue();
    }
}
