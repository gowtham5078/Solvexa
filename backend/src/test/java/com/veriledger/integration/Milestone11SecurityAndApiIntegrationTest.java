package com.veriledger.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m11_sec;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
class Milestone11SecurityAndApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void enforcesRoleIsolationUnauthenticatedRejectionsCorsAndFrontendDiscoveryEndpoints() throws Exception {
        // 1. Unauthenticated requests to protected routes return 401
        mockMvc.perform(get("/api/v1/accounts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/accounts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auditor/auditors")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/proofs/published")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/audit/verify")).andExpect(status().isUnauthorized());

        // 2. CORS preflight allows configured frontend origin and blocks untrusted origin
        mockMvc.perform(options("/api/v1/health")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));

        mockMvc.perform(options("/api/v1/health")
                        .header("Origin", "https://malicious.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());

        // 3. Create CUSTOMER, AUDITOR, and ADMIN accounts
        String customerToken = registerAndLoginCustomer("Cust M11", "cust.m11@veriledger.test");
        String auditorToken = createPrivilegedAndLogin("Aud M11", "aud.m11@veriledger.test", Role.AUDITOR);
        String adminToken = createPrivilegedAndLogin("Adm M11", "adm.m11@veriledger.test", Role.ADMIN);

        // 4. Role isolation: CUSTOMER forbidden from privileged routes
        mockMvc.perform(get("/api/v1/admin/accounts")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/snapshots")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/anchors/merkle-roots")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/attestations/keys")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/proofs/snapshots/" + UUID.randomUUID() + "/generate")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // CUSTOMER can access published solvency summary list & circuits
        mockMvc.perform(get("/api/v1/proofs/published")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 5. AUDITOR can inspect assignments and snapshots, but cannot invoke ADMIN-only endpoints
        mockMvc.perform(get("/api/v1/auditor/assignments/me")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/accounts")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/auditor/auditors")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());

        // 6. ADMIN can fetch available auditors list (shows Aud M11)
        mockMvc.perform(get("/api/v1/auditor/auditors")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].role").value("AUDITOR"))
                .andExpect(jsonPath("$.data[0].email").value("aud.m11@veriledger.test"));
    }

    private String registerAndLoginCustomer(String name, String email) throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name,
                                "email", email,
                                "password", "SecurePass123!"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(reg.getResponse().getContentAsString());
        return json.path("data").path("accessToken").asText();
    }

    private String createPrivilegedAndLogin(String name, String email, Role role) throws Exception {
        userRepository.save(new User(name, email, passwordEncoder.encode("PrivilegedPass123!"), role));
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "PrivilegedPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(login.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }
}
