package com.veriledger.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.identity.dto.LoginRequest;
import com.veriledger.identity.dto.RegisterRequest;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.identity.security.JwtService;
import com.veriledger.redis.RateLimitProperties;
import com.veriledger.redis.RedisRateLimiterService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m13_p4;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.redis.enabled=true",
        "management.health.redis.enabled=true",
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=6379",
        "spring.data.redis.password=veriledger_redis_dev_pass",
        "spring.data.redis.timeout=2000ms",
        "app.rate-limit.enabled=true",
        "app.rate-limit.trusted-proxies=127.0.0.1,::1,0:0:0:0:0:0:0:1",
        "app.rate-limit.login-max-requests=3",
        "app.rate-limit.login-window-seconds=2",
        "app.rate-limit.register-max-requests=2",
        "app.rate-limit.register-window-seconds=3",
        "app.rate-limit.proof-generation-max-requests=2",
        "app.rate-limit.proof-generation-window-seconds=5",
        "app.rate-limit.proof-verification-max-requests=3",
        "app.rate-limit.proof-verification-window-seconds=5"
})
class Milestone13Phase4RateLimitIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @BeforeEach
    @AfterEach
    void clearRateLimitKeys() {
        Set<String> keys = stringRedisTemplate.keys("rate-limit:*");
        if (keys != null && !keys.isEmpty()) {
            stringRedisTemplate.delete(keys);
        }
    }

    @Test
    void loginRateLimitReturns429WithRetryAfterResetsAfterTtlAndHidesInternalKeys() throws Exception {
        String email = "login-rl-" + UUID.randomUUID() + "@veriledger.test";
        userRepository.save(new User("Login User", email, passwordEncoder.encode("StrongPass123!"), Role.CUSTOMER));

        LoginRequest badLogin = new LoginRequest(email, "WrongPass123!");
        String payload = objectMapper.writeValueAsString(badLogin);
        String clientIp = "198.51.100.21";

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", clientIp)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("X-RateLimit-Limit", "3"));
        }

        assertThat(stringRedisTemplate.hasKey("rate-limit:login:" + clientIp)).isTrue();

        MvcResult blocked = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", clientIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"))
                .andReturn();

        String body = blocked.getResponse().getContentAsString();
        assertThat(body).doesNotContain("rate-limit:");
        assertThat(body).doesNotContainIgnoringCase("redis");

        // Different client IP behind trusted proxy is unaffected
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "198.51.100.22")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());

        // Wait for 2-second TTL expiration -> legitimate login recovers
        Thread.sleep(2300L);
        LoginRequest validLogin = new LoginRequest(email, "StrongPass123!");
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", clientIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validLogin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void registrationAndUntrustedProxyHeaderAreRateLimitedSafely() throws Exception {
        String untrustedRemote = "203.0.113.77";

        for (int i = 0; i < 2; i++) {
            RegisterRequest req = new RegisterRequest(
                    "Reg User " + i,
                    "reg-" + UUID.randomUUID() + "@veriledger.test",
                    "StrongPass123!"
            );
            mockMvc.perform(post("/api/v1/auth/register")
                            .with(r -> {
                                r.setRemoteAddr(untrustedRemote);
                                return r;
                            })
                            .header("X-Forwarded-For", "198.51.100." + (100 + i))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated());
        }

        // Key must belong to remoteAddr, ignoring spoofed X-Forwarded-For from untrusted peer
        assertThat(stringRedisTemplate.hasKey("rate-limit:register:" + untrustedRemote)).isTrue();
        assertThat(stringRedisTemplate.hasKey("rate-limit:register:198.51.100.100")).isFalse();

        RegisterRequest thirdReq = new RegisterRequest(
                "Reg User 3",
                "reg-" + UUID.randomUUID() + "@veriledger.test",
                "StrongPass123!"
        );
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(r -> {
                            r.setRemoteAddr(untrustedRemote);
                            return r;
                        })
                        .header("X-Forwarded-For", "198.51.100.199")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(thirdReq)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void proofGenerationIsRateLimitedPerUserAndConcurrentVerificationIsAtomic() throws Exception {
        User admin1 = userRepository.save(new User(
                "Admin One",
                "admin1-" + UUID.randomUUID() + "@veriledger.test",
                passwordEncoder.encode("StrongPass123!"),
                Role.ADMIN
        ));
        User admin2 = userRepository.save(new User(
                "Admin Two",
                "admin2-" + UUID.randomUUID() + "@veriledger.test",
                passwordEncoder.encode("StrongPass123!"),
                Role.ADMIN
        ));
        String token1 = jwtService.generateToken(admin1);
        String token2 = jwtService.generateToken(admin2);

        String sameIp = "198.51.100.55";
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/proofs/snapshots/" + UUID.randomUUID() + "/generate")
                            .header("Authorization", "Bearer " + token1)
                            .header("X-Forwarded-For", sameIp))
                    .andExpect(status().isNotFound());
        }

        assertThat(stringRedisTemplate.hasKey("rate-limit:proof-generation:" + admin1.getId())).isTrue();

        // 3rd call for admin1 hits 429
        mockMvc.perform(post("/api/v1/proofs/snapshots/" + UUID.randomUUID() + "/generate")
                        .header("Authorization", "Bearer " + token1)
                        .header("X-Forwarded-For", sameIp))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // admin2 on identical IP still succeeds past filter
        mockMvc.perform(post("/api/v1/proofs/snapshots/" + UUID.randomUUID() + "/generate")
                        .header("Authorization", "Bearer " + token2)
                        .header("X-Forwarded-For", sameIp))
                .andExpect(status().isNotFound());

        // Atomic Lua concurrency check on proof-verification (limit=3 across 8 concurrent requests)
        String verifyIp = "198.51.100.66";
        String verifyPayload = "{\"proof\":{},\"publicSignals\":[]}";
        int totalRequests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < totalRequests; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/api/v1/proofs/verify-independent")
                                .header("Authorization", "Bearer " + token1)
                                .header("X-Forwarded-For", verifyIp)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(verifyPayload))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
        }
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> task : tasks) {
            futures.add(pool.submit(task));
        }
        ready.await();
        start.countDown();

        int tooManyCount = 0;
        int passedFilterCount = 0;
        for (Future<Integer> future : futures) {
            int status = future.get();
            if (status == 429) {
                tooManyCount++;
            } else {
                passedFilterCount++;
            }
        }
        pool.shutdown();

        assertThat(passedFilterCount).isEqualTo(3);
        assertThat(tooManyCount).isEqualTo(5);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rateLimiterFailsOpenWhenRedisIsUnavailable() {
        RateLimitProperties props = new RateLimitProperties();
        props.setEnabled(true);

        ObjectProvider<StringRedisTemplate> emptyProvider = mock(ObjectProvider.class);
        RedisRateLimiterService noRedisService = new RedisRateLimiterService(emptyProvider, props);
        assertThat(noRedisService.checkLimit("login", "1.2.3.4", 5, 60).allowed()).isTrue();

        ObjectProvider<StringRedisTemplate> failingProvider = mock(ObjectProvider.class);
        StringRedisTemplate failingTemplate = mock(StringRedisTemplate.class);
        org.mockito.Mockito.when(failingProvider.getIfAvailable()).thenReturn(failingTemplate);
        org.mockito.Mockito.when(failingTemplate.execute(
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.any()))
                .thenThrow(new RedisConnectionFailureException("Redis unreachable"));

        RedisRateLimiterService downService = new RedisRateLimiterService(failingProvider, props);
        assertThat(downService.checkLimit("login", "1.2.3.4", 5, 60).allowed()).isTrue();
    }
}
