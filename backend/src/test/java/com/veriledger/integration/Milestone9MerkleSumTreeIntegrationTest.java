package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.audit.service.AuditService;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.merkle.crypto.PoseidonBn254;
import com.veriledger.merkle.dto.MerkleInclusionProofResponse;
import com.veriledger.merkle.dto.MerkleProofStep;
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

import java.math.BigInteger;
import java.util.ArrayList;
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
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m9_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
class Milestone9MerkleSumTreeIntegrationTest {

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
    void poseidonBn254MatchesCircomlibReferenceVector() {
        BigInteger digest = PoseidonBn254.hash5(
                BigInteger.valueOf(1),
                BigInteger.valueOf(2),
                BigInteger.valueOf(3),
                BigInteger.valueOf(4),
                BigInteger.valueOf(5)
        );
        assertThat(PoseidonBn254.toHex64(digest))
                .isEqualTo("0dab9449e4a1398a15224c0b15a49d598b2174d305a316c918125f8feeb123c0");
    }

    @Test
    void merkleSumTreeInclusionProofsTamperingDetectionAnchorComparisonAndImmutability() throws Exception {
        CustomerSession alice = registerAndCreateAccount("Alice M9", "alice.m9@veriledger.test");
        CustomerSession bob = registerAndCreateAccount("Bob M9", "bob.m9@veriledger.test");
        deposit(alice, 450_000L);
        deposit(bob, 250_000L);

        UserSession admin = createUserAndLogin("Admin M9", "admin.m9@veriledger.test", Role.ADMIN);
        UserSession auditor = createUserAndLogin("Auditor M9", "auditor.m9@veriledger.test", Role.AUDITOR);

        // 1. Unapproved RECONCILED snapshot cannot build Merkle Sum Tree (422)
        UUID snapshotId = generateSnapshot(admin.token());
        mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isUnprocessableEntity());

        // 2. Approve snapshot and build Poseidon Merkle Sum Tree
        assignAndApprove(admin.token(), auditor, snapshotId);

        MvcResult buildRes = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/build")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.leafCount").value(16))
                .andExpect(jsonPath("$.data.treeDepth").value(4))
                .andExpect(jsonPath("$.data.rootSumMinor").value(700_000L))
                .andExpect(jsonPath("$.data.hashAlgorithm").value(PoseidonBn254.HASH_ALGORITHM))
                .andReturn();

        String rootHash = objectMapper.readTree(buildRes.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();
        assertThat(rootHash).hasSize(64);

        // 3. Customer inclusion proof: Alice can fetch her own proof, but cannot fetch Bob's (403)
        mockMvc.perform(get("/api/v1/merkle/snapshots/" + snapshotId + "/accounts/" + bob.accountId() + "/proof")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isForbidden());

        MvcResult proofRes = mockMvc.perform(get("/api/v1/merkle/snapshots/" + snapshotId + "/accounts/" + alice.accountId() + "/proof")
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balanceMinor").value(450_000L))
                .andExpect(jsonPath("$.data.rootSumMinor").value(700_000L))
                .andExpect(jsonPath("$.data.treeDepth").value(4))
                .andReturn();

        MerkleInclusionProofResponse validProof = objectMapper.treeToValue(
                objectMapper.readTree(proofRes.getResponse().getContentAsString()).path("data"),
                MerkleInclusionProofResponse.class
        );
        assertThat(validProof.siblings()).hasSize(4);

        // Verify valid inclusion proof
        mockMvc.perform(post("/api/v1/merkle/verify-proof")
                        .header("Authorization", "Bearer " + alice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validProof)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.computedRootHash").value(rootHash))
                .andExpect(jsonPath("$.data.computedRootSumMinor").value(700_000L));

        // 4. Step 9.7 tampering checks: every mutation must fail verification
        // 4a. Changed balance
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor() + 100L, validProof.saltHex(),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings()
        ));

        // 4b. Changed salt
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), flipHexChar(validProof.saltHex()),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings()
        ));

        // 4c. Changed leaf hash
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                flipHexChar(validProof.leafHash()), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings()
        ));

        // 4d. Changed parent / root sum
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor() + 1L,
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings()
        ));

        // 4e. Changed parent hash via mutated sibling sum
        List<MerkleProofStep> mutatedSiblingSum = new ArrayList<>(validProof.siblings());
        MerkleProofStep first = mutatedSiblingSum.getFirst();
        mutatedSiblingSum.set(0, new MerkleProofStep(
                first.level(), first.siblingIndex(), first.siblingOnLeft(),
                first.siblingHash(), first.siblingSumMinor() + 50L
        ));
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), mutatedSiblingSum
        ));

        // 4f. Incorrect sibling path (flip sibling hash)
        List<MerkleProofStep> mutatedSiblingHash = new ArrayList<>(validProof.siblings());
        mutatedSiblingHash.set(0, new MerkleProofStep(
                first.level(), first.siblingIndex(), first.siblingOnLeft(),
                flipHexChar(first.siblingHash()), first.siblingSumMinor()
        ));
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), mutatedSiblingHash
        ));

        // 4g. Incorrect snapshot ID
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                UUID.randomUUID(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings()
        ));

        // 4h. Incorrect root hash
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                validProof.leafHash(), flipHexChar(validProof.rootHash()), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings()
        ));

        // 4i. Incorrect leaf count / truncated sibling path
        assertProofInvalid(alice.token(), new MerkleInclusionProofResponse(
                validProof.snapshotId(), validProof.treeId(), validProof.accountId(),
                validProof.leafIndex(), validProof.balanceMinor(), validProof.saltHex(),
                validProof.leafHash(), validProof.rootHash(), validProof.rootSumMinor(),
                validProof.treeDepth(), validProof.hashAlgorithm(), validProof.siblings().subList(0, 3)
        ));

        // 5. External anchor comparison (ADMIN triggers anchor & compare; AUDITOR gets 403 on mutations)
        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshotId,
                                "merkleRoot", rootHash
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/compare-anchor")
                        .header("Authorization", "Bearer " + auditor.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshotId + "/compare-anchor")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.recomputedRootHash").value(rootHash))
                .andExpect(jsonPath("$.data.recomputedRootSumMinor").value(700_000L));

        mockMvc.perform(get("/api/v1/merkle/snapshots/" + snapshotId)
                        .header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anchorMatch").value(true));

        // 6. Anchor mismatch detection on a second snapshot -> API rejects mismatched root (422), and DB tamper caught by compare-anchor -> 409 Conflict
        deposit(alice, 50_000L);
        UUID snapshot2 = generateSnapshot(admin.token());
        assignAndApprove(admin.token(), auditor, snapshot2);
        MvcResult buildRes2 = mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshot2 + "/build")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isCreated())
                .andReturn();
        String rootHash2 = objectMapper.readTree(buildRes2.getResponse().getContentAsString())
                .path("data").path("rootHash").asText();

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshot2,
                                "merkleRoot", "f".repeat(64)
                        ))))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(post("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "snapshotId", snapshot2,
                                "merkleRoot", rootHash2
                        ))))
                .andExpect(status().isCreated());
        jdbcTemplate.update(
                "UPDATE external_anchors SET merkle_root = ? WHERE snapshot_id = ?",
                "f".repeat(64), snapshot2
        );

        mockMvc.perform(post("/api/v1/merkle/snapshots/" + snapshot2 + "/compare-anchor")
                        .header("Authorization", "Bearer " + admin.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.valid").value(false));

        // 7. Immutability triggers block UPDATE and DELETE on merkle_nodes and merkle_leaves
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE merkle_leaves SET balance_minor = 1"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM merkle_leaves"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE merkle_nodes SET node_sum_minor = 1"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM merkle_nodes"))
                .isInstanceOf(DataAccessException.class);

        // 8. Verify audit hash chain remains valid
        assertThat(auditService.verifyHashChain().valid()).isTrue();
    }

    private void assertProofInvalid(String token, MerkleInclusionProofResponse tamperedProof) throws Exception {
        mockMvc.perform(post("/api/v1/merkle/verify-proof")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tamperedProof)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false));
    }

    private String flipHexChar(String hex) {
        char replacement = hex.charAt(0) == 'a' ? 'b' : 'a';
        return replacement + hex.substring(1);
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
                                "findings", "Verified for Merkle Sum Tree"
                        ))))
                .andExpect(status().isCreated());
    }

    private void deposit(CustomerSession customer, long amountMinor) throws Exception {
        mockMvc.perform(post("/api/v1/transactions/deposit")
                        .header("Authorization", "Bearer " + customer.token())
                        .header("Idempotency-Key", "m9-dep-" + UUID.randomUUID())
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
