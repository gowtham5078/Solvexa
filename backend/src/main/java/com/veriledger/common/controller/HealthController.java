package com.veriledger.common.controller;

import com.veriledger.common.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final String applicationName;
    private final boolean redisEnabled;
    private final boolean kafkaEnabled;
    private final Optional<RedisConnectionFactory> redisConnectionFactory;
    private final Optional<JdbcTemplate> jdbcTemplate;

    public HealthController(
            @Value("${spring.application.name:veriledger}") String applicationName,
            @Value("${app.redis.enabled:false}") boolean redisEnabled,
            Optional<RedisConnectionFactory> redisConnectionFactory) {
        this(applicationName, redisEnabled, false, redisConnectionFactory, Optional.empty());
    }

    @Autowired
    public HealthController(
            @Value("${spring.application.name:veriledger}") String applicationName,
            @Value("${app.redis.enabled:false}") boolean redisEnabled,
            @Value("${app.kafka.enabled:false}") boolean kafkaEnabled,
            Optional<RedisConnectionFactory> redisConnectionFactory,
            Optional<JdbcTemplate> jdbcTemplate) {
        this.applicationName = applicationName;
        this.redisEnabled = redisEnabled;
        this.kafkaEnabled = kafkaEnabled;
        this.redisConnectionFactory = redisConnectionFactory;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public ApiResponse<Map<String, String>> health() {
        String dbStatus = checkDatabaseStatus();
        String redisStatus = checkRedisStatus();
        boolean healthy = !"DOWN".equals(dbStatus);
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("service", applicationName);
        payload.put("status", healthy ? "UP" : "DEGRADED");
        payload.put("database", dbStatus);
        payload.put("redis", redisStatus);
        payload.put("kafka", kafkaEnabled ? "ENABLED" : "DISABLED");
        return ApiResponse.ok(healthy ? "Service is running" : "Service degraded", payload);
    }

    private String checkDatabaseStatus() {
        if (jdbcTemplate.isEmpty()) {
            return "UNKNOWN";
        }
        try {
            Integer ok = jdbcTemplate.get().queryForObject("SELECT 1", Integer.class);
            return (ok != null && ok == 1) ? "UP" : "DOWN";
        } catch (RuntimeException ex) {
            return "DOWN";
        }
    }

    private String checkRedisStatus() {
        if (!redisEnabled || redisConnectionFactory.isEmpty()) {
            return "DISABLED";
        }
        try (RedisConnection conn = redisConnectionFactory.get().getConnection()) {
            String pong = conn.ping();
            return "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN";
        } catch (RuntimeException ex) {
            return "DOWN";
        }
    }
}
