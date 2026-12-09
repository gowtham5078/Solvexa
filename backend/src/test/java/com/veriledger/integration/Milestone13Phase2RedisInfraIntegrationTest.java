package com.veriledger.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_m13_p2;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false",
        "app.redis.enabled=true",
        "management.health.redis.enabled=true",
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=6379",
        "spring.data.redis.password=veriledger_redis_dev_pass",
        "spring.data.redis.timeout=2000ms"
})
class Milestone13Phase2RedisInfraIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RedisConnectionFactory connectionFactory;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisTemplate<String, Object> jsonRedisTemplate;

    @Test
    void redisConnectsRespondsToPingSerializesJsonReportsHealthAndRejectsBadPassword() throws Exception {
        // 1. Live PING check
        try (RedisConnection conn = connectionFactory.getConnection()) {
            assertThat(conn.ping()).isEqualToIgnoringCase("PONG");
        }

        // 2. String and JSON template round-trip (non-native serialization)
        String key = "test:phase2:" + UUID.randomUUID();
        stringRedisTemplate.opsForValue().set(key, "veriledger-ok", Duration.ofSeconds(10));
        assertThat(stringRedisTemplate.opsForValue().get(key)).isEqualTo("veriledger-ok");
        stringRedisTemplate.delete(key);

        String jsonKey = "test:phase2:json:" + UUID.randomUUID();
        SamplePayload payload = new SamplePayload("M13", Instant.parse("2026-12-06T00:00:00Z"), 42L);
        jsonRedisTemplate.opsForValue().set(jsonKey, payload, Duration.ofSeconds(10));
        Object loaded = jsonRedisTemplate.opsForValue().get(jsonKey);
        assertThat(loaded).isInstanceOf(SamplePayload.class);
        assertThat(((SamplePayload) loaded).amountMinor()).isEqualTo(42L);
        jsonRedisTemplate.delete(jsonKey);

        // 3. Health endpoints expose Redis UP and DB UP
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.database").value("UP"))
                .andExpect(jsonPath("$.data.redis").value("UP"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // 4. Incorrect credentials rejected cleanly
        RedisStandaloneConfiguration badConfig = new RedisStandaloneConfiguration("localhost", 6379);
        badConfig.setPassword(RedisPassword.of("wrong-redis-password"));
        LettuceConnectionFactory badFactory = new LettuceConnectionFactory(badConfig);
        badFactory.afterPropertiesSet();
        try {
            assertThatThrownBy(() -> {
                try (RedisConnection conn = badFactory.getConnection()) {
                    conn.ping();
                }
            }).isInstanceOf(RedisConnectionFailureException.class);
        } finally {
            badFactory.destroy();
        }
    }

    public record SamplePayload(String label, Instant timestamp, long amountMinor) {
    }
}
