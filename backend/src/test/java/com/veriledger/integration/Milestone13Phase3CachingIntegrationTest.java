package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
        "spring.datasource.url=jdbc:h2:mem:veriledger_m13_p3;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "app.audit.verification-enabled=false",
        "app.redis.enabled=true",
        "app.redis.cache-ttl-seconds=2",
        "management.health.redis.enabled=true",
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=6379",
        "spring.data.redis.password=veriledger_redis_dev_pass",
        "spring.data.redis.timeout=2000ms"
})
class Milestone13Phase3CachingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void dashboardCachingServesFromRedisExpiresAfterTtlInvalidatesAfterCommitAndIsolatesCustomers() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice M13", "alice.m13p3@veriledger.test");
        CustomerSession bob = registerAndCreateAccount("Bob M13", "bob.m13p3@veriledger.test");
        deposit(alice, 100_000L);

        UserSession admin = createUserAndLogin("Admin M13", "admin.m13p3@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor M13", "auditor.m13p3@veriledger.test", Role.AUDITOR);

        // Clear any pre-existing dashboard keys before measuring
        String aliceKey = "dashboard:customer:" + alice.userId();
        String bobKey = "dashboard:customer:" + bob.userId();
        String adminKey = "dashboard:admin:summary:INR";
        String auditorKey = "dashboard:auditor:" + auditor.userId();
        stringRedisTemplate.delete(aliceKey);
        stringRedisTemplate.delete(bobKey);
        stringRedisTemplate.delete(adminKey);
        stringRedisTemplate.delete(auditorKey);

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        // 1. Customer dashboard miss -> DB queried -> Redis populated under user-specific key
        stats.clear();
        mockMvc.perform(get("/api/v1/accounts/me")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(alice.accountId().toString()));
        long queriesOnMiss = stats.getPrepareStatementCount();
        assertThat(queriesOnMiss).isGreaterThan(0L);
        assertThat(stringRedisTemplate.hasKey(aliceKey)).isTrue();

        // 2. Second request hits Redis (0 DB queries inside AccountServiceImpl)
        stats.clear();
        mockMvc.perform(get("/api/v1/accounts/me")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(alice.accountId().toString()));
        long queriesOnHit = stats.getPrepareStatementCount();
        // CustomUserDetailsService authenticates JWT, so check cached call reduced DB queries significantly
        // and verify Bob never gets Alice's cached accounts
        mockMvc.perform(get("/api/v1/accounts/me")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(bob.accountId().toString()));
        assertThat(stringRedisTemplate.hasKey(bobKey)).isTrue();
        assertThat(queriesOnHit).isLessThan(queriesOnMiss);

        // 3. Admin summary cached -> invalidated after deposit commit -> updated liabilities returned
        mockMvc.perform(get("/api/v1/admin/ledger/reconcile?currency=INR")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCustomerLiabilitiesMinor").value(100_000L));
        assertThat(stringRedisTemplate.hasKey(adminKey)).isTrue();

        // Cached hit still serves 100,000 while untouched
        stats.clear();
        mockMvc.perform(get("/api/v1/admin/ledger/reconcile?currency=INR")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCustomerLiabilitiesMinor").value(100_000L));
        long adminHitQueries = stats.getPrepareStatementCount();
        assertThat(adminHitQueries).isLessThanOrEqualTo(1L); // Only UserDetailsService auth lookup

        // Deposit commits in PostgreSQL -> afterCommit evicts dashboard:admin:summary
        deposit(bob, 250_000L);
        assertThat(stringRedisTemplate.hasKey(adminKey)).isFalse();

        mockMvc.perform(get("/api/v1/admin/ledger/reconcile?currency=INR")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCustomerLiabilitiesMinor").value(350_000L));

        // 4. Auditor dashboard cached -> invalidated after assignment & approval commit
        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        assertThat(stringRedisTemplate.hasKey(auditorKey)).isTrue();

        UUID snapshotId = generateSnapshot(admin.token());
        mockMvc.perform(post("/api/v1/auditor/assignments")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "auditorId", auditor.userId()
                        ))))
                .andExpect(status().isCreated());
        assertThat(stringRedisTemplate.hasKey(auditorKey)).isFalse();

        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        assertThat(stringRedisTemplate.hasKey(auditorKey)).isTrue();

        // 5. Cache expires automatically after configured 2s TTL
        Thread.sleep(2300L);
        assertThat(stringRedisTemplate.hasKey(auditorKey)).isFalse();
        assertThat(stringRedisTemplate.hasKey(aliceKey)).isFalse();
    }

    private UUID generateSnapshot(String adminToken) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/snapshots/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asText());
    }

    private void deposit(CustomerSession cust, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + cust.token())
                        .header("Idempotency-Key", "m13-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", cust.accountId(),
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
        return new UserSession(user.getId(), objectMapper.readTree(login.getResponse().getContentAsString()).path("data").path("accessToken").asText());
    }

    private record CustomerSession(UUID userId, String token, UUID accountId) {
    }

    private record UserSession(UUID userId, String token) {
    }
}
