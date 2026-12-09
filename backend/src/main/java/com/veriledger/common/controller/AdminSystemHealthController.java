package com.veriledger.common.controller;

import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.service.AuditChainVerificationScheduler;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.dto.SystemHealthResponse;
import com.veriledger.common.response.ApiResponse;
import com.veriledger.events.consumer.ConsumerFailureLogRepository;
import com.veriledger.events.outbox.OutboxEventRepository;
import com.veriledger.events.outbox.OutboxStatus;
import com.veriledger.transaction.entity.TransactionStatus;
import com.veriledger.transaction.repository.TransactionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/v1/admin/system-health")
@PreAuthorize("hasRole('ADMIN')")
public class AdminSystemHealthController {

    private final JdbcTemplate jdbcTemplate;
    private final boolean redisEnabled;
    private final Optional<RedisConnectionFactory> redisConnectionFactory;
    private final boolean kafkaEnabled;
    private final OutboxEventRepository outboxEventRepository;
    private final ConsumerFailureLogRepository consumerFailureLogRepository;
    private final AuditService auditService;
    private final Optional<AuditChainVerificationScheduler> auditVerificationScheduler;
    private final TransactionRepository transactionRepository;
    private final MeterRegistry meterRegistry;

    public AdminSystemHealthController(
            JdbcTemplate jdbcTemplate,
            @Value("${app.redis.enabled:false}") boolean redisEnabled,
            Optional<RedisConnectionFactory> redisConnectionFactory,
            @Value("${app.kafka.enabled:false}") boolean kafkaEnabled,
            OutboxEventRepository outboxEventRepository,
            ConsumerFailureLogRepository consumerFailureLogRepository,
            AuditService auditService,
            Optional<AuditChainVerificationScheduler> auditVerificationScheduler,
            TransactionRepository transactionRepository,
            MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisEnabled = redisEnabled;
        this.redisConnectionFactory = redisConnectionFactory;
        this.kafkaEnabled = kafkaEnabled;
        this.outboxEventRepository = outboxEventRepository;
        this.consumerFailureLogRepository = consumerFailureLogRepository;
        this.auditService = auditService;
        this.auditVerificationScheduler = auditVerificationScheduler;
        this.transactionRepository = transactionRepository;
        this.meterRegistry = meterRegistry;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<SystemHealthResponse>> getSystemHealth() {
        String dbStatus = checkDatabase();
        String redisStatus = checkRedis();
        AuditChainVerificationResponse auditCheck = auditVerificationScheduler
                .flatMap(AuditChainVerificationScheduler::getLastVerification)
                .orElseGet(auditService::verifyHashChain);

        double proofCount = 0.0;
        double proofMeanMs = 0.0;
        Timer proofTimer = meterRegistry.find("veriledger.zk.proof.generation").timer();
        if (proofTimer != null) {
            proofCount = proofTimer.count();
            proofMeanMs = proofTimer.mean(TimeUnit.MILLISECONDS);
        }

        double apiCount = meterRegistry.find("http.server.requests").timers().stream()
                .mapToLong(Timer::count)
                .sum();

        SystemHealthResponse response = new SystemHealthResponse(
                "UP".equals(dbStatus) ? "UP" : "DEGRADED",
                dbStatus,
                redisStatus,
                kafkaEnabled,
                outboxEventRepository.countByStatus(OutboxStatus.PENDING),
                outboxEventRepository.countByStatus(OutboxStatus.PUBLISHED),
                outboxEventRepository.countByStatus(OutboxStatus.FAILED),
                consumerFailureLogRepository.count(),
                auditCheck.valid(),
                auditCheck.checkedEvents(),
                transactionRepository.countByStatus(TransactionStatus.FAILED),
                proofCount,
                Math.round(proofMeanMs * 100.0) / 100.0,
                apiCount,
                Instant.now()
        );
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    private String checkDatabase() {
        try {
            Integer res = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return Integer.valueOf(1).equals(res) ? "UP" : "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }

    private String checkRedis() {
        if (!redisEnabled || redisConnectionFactory.isEmpty()) {
            return "DISABLED";
        }
        try (RedisConnection conn = redisConnectionFactory.get().getConnection()) {
            return "PONG".equalsIgnoreCase(conn.ping()) ? "UP" : "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }
}
