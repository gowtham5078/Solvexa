package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.attestation.service.Ed25519AttestationCrypto;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.identity.security.JwtService;
import com.veriledger.proof.dto.ProofJobStatus;
import com.veriledger.proof.dto.ProofJobStatusResponse;
import com.veriledger.proof.engine.ZkEngineClient;
import com.veriledger.redis.RedisProofJobService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m13_p5;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.redis.enabled=true",
        "management.health.redis.enabled=true",
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=6379",
        "spring.data.redis.password=veriledger_redis_dev_pass",
        "spring.data.redis.timeout=2000ms",
        "app.rate-limit.enabled=false",
        "app.zk.job-ttl-seconds=60"
})
class Milestone13Phase5ProofJobIntegrationTest {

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

    @MockitoSpyBean
    private ZkEngineClient zkEngineClient;

    @BeforeEach
    @AfterEach
    void cleanup() {
        reset(zkEngineClient);
        Set<String> keys = stringRedisTemplate.keys("proof:job:*");
        if (keys != null && !keys.isEmpty()) {
            stringRedisTemplate.delete(keys);
        }
    }

    @Test
    void asyncProofJobLifecycleQueuedProcessingCompletedFailedAuthAndTtl() throws Exception {
        CustomerSession alice = createCustomerWithAccount("Alice P5", "alice.p5-" + UUID.randomUUID() + "@veriledger.test");
        CustomerSession bob = createCustomerWithAccount("Bob P5", "bob.p5-" + UUID.randomUUID() + "@veriledger.test");
        deposit(alice, 400_000L);

        User adminUser = createPrivilegedUser("Admin P5", "admin.p5-" + UUID.randomUUID() + "@veriledger.test", Role.ADMIN);
        User auditorUser = createPrivilegedUser("Auditor P5", "auditor.p5-" + UUID.randomUUID() + "@veriledger.test", Role.AUDITOR);
        String adminToken = jwtService.generateToken(adminUser);
        String auditorToken = jwtService.generateToken(auditorUser);

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair bankKeyPair = kpg.generateKeyPair();
        String keyId = "bank-p5-" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "institution", "Demo Bank",
                                "keyId", keyId,
                                "publicKeyBase64", Base64.getEncoder().encodeToString(bankKeyPair.getPublic().getEncoded()),
                                "validFrom", Instant.now().minus(1, ChronoUnit.DAYS),
                                "validUntil", Instant.now().plus(30, ChronoUnit.DAYS)
                        ))))
                .andExpect(status().isCreated());

        UUID snapshotId = generateSnapshot(adminToken);
        assignAndApprove(adminToken, auditorUser.getId(), auditorToken, snapshotId);
        buildMerkleTreeAndAnchor(adminToken, adminToken, snapshotId);
        submitAttestation(adminToken, snapshotId, 600_000L, keyId, bankKeyPair.getPrivate());

        // 1. Intercept prover to pause cleanly in PROCESSING state
        CountDownLatch enteredProver = new CountDownLatch(1);
        CountDownLatch releaseProver = new CountDownLatch(1);
        doAnswer(invocation -> {
            enteredProver.countDown();
            releaseProver.await(10, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(zkEngineClient).generateProof(anyMap());

        MvcResult queuedRes = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate-async")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("QUEUED"))
                .andExpect(jsonPath("$.data.progress").value(10))
                .andExpect(jsonPath("$.data.snapshotId").value(snapshotId.toString()))
                .andReturn();

        UUID jobId = UUID.fromString(
                objectMapper.readTree(queuedRes.getResponse().getContentAsString())
                        .path("data").path("jobId").asText()
        );
        assertThat(stringRedisTemplate.hasKey(RedisProofJobService.keyFor(jobId))).isTrue();

        assertThat(enteredProver.await(5, TimeUnit.SECONDS)).isTrue();

        // While worker is inside prover, status in Redis must be PROCESSING
        mockMvc.perform(get("/api/v1/proofs/jobs/" + jobId + "/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.progress").value(45));

        // Unauthorized cross-user access must return 403 Forbidden; anonymous returns 401
        mockMvc.perform(get("/api/v1/proofs/jobs/" + jobId + "/status")
                        .header("Authorization", "Bearer " + bob.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/proofs/jobs/" + jobId + "/status"))
                .andExpect(status().isUnauthorized());

        releaseProver.countDown();

        // Poll until COMPLETED (Node.js Groth16 startup under load can take several seconds)
        String completedStatus = null;
        String generatedProofId = null;
        for (int i = 0; i < 120; i++) {
            MvcResult poll = mockMvc.perform(get("/api/v1/proofs/jobs/" + jobId + "/status")
                            .header("Authorization", "Bearer " + auditorToken))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode data = objectMapper.readTree(poll.getResponse().getContentAsString()).path("data");
            completedStatus = data.path("status").asText();
            if ("COMPLETED".equals(completedStatus) || "FAILED".equals(completedStatus)) {
                generatedProofId = data.path("proofId").asText(null);
                break;
            }
            Thread.sleep(200L);
        }

        assertThat(completedStatus).isEqualTo("COMPLETED");
        assertThat(generatedProofId).isNotBlank();

        // Authoritative proof record exists in PostgreSQL
        mockMvc.perform(get("/api/v1/proofs/" + generatedProofId)
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFIED_SOLVENT"))
                .andExpect(jsonPath("$.data.solvent").value(true));

        // 2. FAILED job transition when proving throws
        reset(zkEngineClient);
        doThrow(new RuntimeException("Simulated witness synthesis failure"))
                .when(zkEngineClient).generateProof(anyMap());

        MvcResult failedQueue = mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate-async")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isAccepted())
                .andReturn();
        UUID failedJobId = UUID.fromString(
                objectMapper.readTree(failedQueue.getResponse().getContentAsString())
                        .path("data").path("jobId").asText()
        );

        JsonNode failedData = null;
        for (int i = 0; i < 30; i++) {
            MvcResult poll = mockMvc.perform(get("/api/v1/proofs/jobs/" + failedJobId + "/status")
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode candidate = objectMapper.readTree(poll.getResponse().getContentAsString()).path("data");
            if ("FAILED".equals(candidate.path("status").asText())) {
                failedData = candidate;
                break;
            }
            Thread.sleep(100L);
        }
        assertThat(failedData).isNotNull();
        assertThat(failedData.path("message").asText()).contains("Simulated witness synthesis failure");
        assertThat(failedData.path("proofId").isNull()).isTrue();

        // 3. TTL retention in Redis (configured 60s) and live TTL expiration check (2s job)
        Long configuredTtl = stringRedisTemplate.getExpire(RedisProofJobService.keyFor(failedJobId), TimeUnit.SECONDS);
        assertThat(configuredTtl).isNotNull().isBetween(1L, 60L);

        RedisProofJobService shortTtlService = new RedisProofJobService(
                new org.springframework.beans.factory.ObjectProvider<>() {
                    @Override
                    public StringRedisTemplate getObject(Object... args) {
                        return stringRedisTemplate;
                    }

                    @Override
                    public StringRedisTemplate getIfAvailable() {
                        return stringRedisTemplate;
                    }

                    @Override
                    public StringRedisTemplate getIfUnique() {
                        return stringRedisTemplate;
                    }

                    @Override
                    public StringRedisTemplate getObject() {
                        return stringRedisTemplate;
                    }
                },
                objectMapper,
                2L
        );
        ProofJobStatusResponse shortLivedJob = shortTtlService.createQueuedJob(snapshotId, adminUser.getId());
        mockMvc.perform(get("/api/v1/proofs/jobs/" + shortLivedJob.jobId() + "/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("QUEUED"));

        Thread.sleep(2300L);
        mockMvc.perform(get("/api/v1/proofs/jobs/" + shortLivedJob.jobId() + "/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound());

        // 4. Backward compatibility: synchronous endpoint still returns 201 Created with ProofRecordResponse
        reset(zkEngineClient);
        mockMvc.perform(post("/api/v1/proofs/snapshots/" + snapshotId + "/generate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("VERIFIED_SOLVENT"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void proofJobServiceFallsBackToMemoryWhenRedisDisabled() {
        ObjectProvider<StringRedisTemplate> emptyProvider = mock(ObjectProvider.class);
        RedisProofJobService fallbackService = new RedisProofJobService(emptyProvider, objectMapper, 60L);

        UUID snapshotId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        ProofJobStatusResponse queued = fallbackService.createQueuedJob(snapshotId, userId);
        assertThat(queued.status()).isEqualTo(ProofJobStatus.QUEUED);

        fallbackService.markProcessing(queued.jobId(), "Running");
        UUID proofId = UUID.randomUUID();
        fallbackService.markCompleted(queued.jobId(), proofId);

        ProofJobStatusResponse loaded = fallbackService.getJob(queued.jobId()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(ProofJobStatus.COMPLETED);
        assertThat(loaded.proofId()).isEqualTo(proofId);
    }

    private CustomerSession createCustomerWithAccount(String name, String email) throws Exception {
        User user = userRepository.save(new User(name, email, passwordEncoder.encode("StrongPass123!"), Role.CUSTOMER));
        String token = jwtService.generateToken(user);
        MvcResult accRes = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("currency", "INR"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID accountId = UUID.fromString(
                objectMapper.readTree(accRes.getResponse().getContentAsString()).path("data").path("id").asText()
        );
        return new CustomerSession(user.getId(), accountId, token);
    }

    private User createPrivilegedUser(String name, String email, Role role) {
        return userRepository.save(new User(name, email, passwordEncoder.encode("StrongPass123!"), role));
    }

    private void deposit(CustomerSession customer, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "p5-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "accountId", customer.accountId(),
                                "amountMinor", amountMinor,
                                "currency", "INR"
                        ))))
                .andExpect(status().isCreated());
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

    private void assignAndApprove(String adminToken, UUID auditorId, String auditorToken, UUID snapshotId) throws Exception {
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
                                "findings", "Approved for async ZK proof"
                        ))))
                .andExpect(status().isCreated());
    }

    private void buildMerkleTreeAndAnchor(String adminToken, String auditorToken, UUID snapshotId) throws Exception {
        MvcResult build = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        String rootHash = objectMapper.readTree(build.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", rootHash
                        ))))
                .andExpect(status().isCreated());
    }

    private void submitAttestation(
            String auditorToken,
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

        mockMvc.perform(post("/api/v1/attestations")
                        .header("Authorization", "Bearer " + auditorToken)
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
                .andExpect(status().isCreated());
    }

    private record CustomerSession(UUID userId, UUID accountId, String token) {
    }
}
