package com.veriledger.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.veriledger.proof.dto.ProofJobStatus;
import com.veriledger.proof.dto.ProofJobStatusResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RedisProofJobService {

    private static final Logger log = LoggerFactory.getLogger(RedisProofJobService.class);
    private static final String KEY_PREFIX = "proof:job:";
    private static final int MAX_FALLBACK_ENTRIES = 500;

    private static final DefaultRedisScript<String> ATOMIC_UPDATE_SCRIPT;

    static {
        ATOMIC_UPDATE_SCRIPT = new DefaultRedisScript<>();
        ATOMIC_UPDATE_SCRIPT.setScriptText(
                """
                local existing = redis.call('GET', KEYS[1])
                if not existing then
                  return nil
                end
                local doc = cjson.decode(existing)
                doc.status = ARGV[1]
                doc.progress = tonumber(ARGV[2])
                doc.message = ARGV[3]
                if ARGV[4] ~= '' then
                  doc.proofId = ARGV[4]
                end
                doc.updatedAt = ARGV[5]
                local encoded = cjson.encode(doc)
                redis.call('SET', KEYS[1], encoded, 'EX', tonumber(ARGV[6]))
                return encoded
                """
        );
        ATOMIC_UPDATE_SCRIPT.setResultType(String.class);
    }

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final long jobTtlSeconds;
    private final Map<UUID, FallbackJobEntry> fallbackStore = new ConcurrentHashMap<>();

    public RedisProofJobService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            @Value("${app.zk.job-ttl-seconds:3600}") long jobTtlSeconds) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper;
        this.jobTtlSeconds = Math.max(1L, jobTtlSeconds);
    }

    public ProofJobStatusResponse createQueuedJob(UUID snapshotId, UUID requestedBy) {
        Instant now = Instant.now();
        ProofJobStatusResponse job = new ProofJobStatusResponse(
                UUID.randomUUID(),
                snapshotId,
                requestedBy,
                ProofJobStatus.QUEUED,
                10,
                "Proof generation job queued",
                null,
                now,
                now
        );
        saveJob(job);
        return job;
    }

    public Optional<ProofJobStatusResponse> markProcessing(UUID jobId, String message) {
        return updateJob(jobId, ProofJobStatus.PROCESSING, 45, message, null);
    }

    public Optional<ProofJobStatusResponse> markCompleted(UUID jobId, UUID proofId) {
        return updateJob(jobId, ProofJobStatus.COMPLETED, 100, "Proof generated and verified", proofId);
    }

    public Optional<ProofJobStatusResponse> markFailed(UUID jobId, String errorMessage) {
        String safeMessage = sanitizeMessage(errorMessage);
        return updateJob(jobId, ProofJobStatus.FAILED, 100, safeMessage, null);
    }

    public Optional<ProofJobStatusResponse> getJob(UUID jobId) {
        if (jobId == null) {
            return Optional.empty();
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate != null) {
            try {
                String json = redisTemplate.opsForValue().get(keyFor(jobId));
                if (json != null && !json.isBlank()) {
                    return Optional.of(objectMapper.readValue(json, ProofJobStatusResponse.class));
                }
            } catch (Exception ex) {
                log.warn("Failed reading proof job {} from Redis; checking local fallback: {}", jobId, ex.getMessage());
            }
        }
        FallbackJobEntry entry = fallbackStore.get(jobId);
        if (entry == null || Instant.now().isAfter(entry.expiresAt())) {
            fallbackStore.remove(jobId);
            return Optional.empty();
        }
        return Optional.of(entry.job());
    }

    private Optional<ProofJobStatusResponse> updateJob(
            UUID jobId,
            ProofJobStatus status,
            int progress,
            String message,
            UUID proofId) {
        String nowIso = Instant.now().toString();
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate != null) {
            try {
                String updatedJson = redisTemplate.execute(
                        ATOMIC_UPDATE_SCRIPT,
                        Collections.singletonList(keyFor(jobId)),
                        status.name(),
                        String.valueOf(progress),
                        message != null ? message : "",
                        proofId != null ? proofId.toString() : "",
                        nowIso,
                        String.valueOf(jobTtlSeconds)
                );
                if (updatedJson != null && !updatedJson.isBlank()) {
                    return Optional.of(objectMapper.readValue(updatedJson, ProofJobStatusResponse.class));
                }
            } catch (Exception ex) {
                log.warn("Atomic Redis update failed for proof job {}; falling back to read-modify-write: {}",
                        jobId, ex.getMessage());
            }
        }
        Optional<ProofJobStatusResponse> existingOpt = getJob(jobId);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        ProofJobStatusResponse existing = existingOpt.get();
        ProofJobStatusResponse updated = new ProofJobStatusResponse(
                existing.jobId(),
                existing.snapshotId(),
                existing.requestedBy(),
                status,
                progress,
                message,
                proofId,
                existing.createdAt(),
                Instant.now()
        );
        saveJob(updated);
        return Optional.of(updated);
    }

    private void saveJob(ProofJobStatusResponse job) {
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate != null) {
            try {
                String payload = objectMapper.writeValueAsString(job);
                redisTemplate.opsForValue().set(keyFor(job.jobId()), payload, Duration.ofSeconds(jobTtlSeconds));
                return;
            } catch (Exception ex) {
                log.warn("Failed persisting proof job {} to Redis; using local fallback: {}", job.jobId(), ex.getMessage());
            }
        }
        Instant now = Instant.now();
        if (fallbackStore.size() >= MAX_FALLBACK_ENTRIES) {
            fallbackStore.entrySet().removeIf(e -> now.isAfter(e.getValue().expiresAt()));
            if (fallbackStore.size() >= MAX_FALLBACK_ENTRIES) {
                fallbackStore.entrySet().stream()
                        .min((a, b) -> a.getValue().expiresAt().compareTo(b.getValue().expiresAt()))
                        .ifPresent(oldest -> fallbackStore.remove(oldest.getKey()));
            }
        }
        fallbackStore.put(job.jobId(), new FallbackJobEntry(job, now.plusSeconds(jobTtlSeconds)));
    }

    private String sanitizeMessage(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return "Proof generation failed";
        }
        String trimmed = errorMessage.trim();
        return trimmed.length() > 400 ? trimmed.substring(0, 400) : trimmed;
    }

    public static String keyFor(UUID jobId) {
        return KEY_PREFIX + jobId;
    }

    private record FallbackJobEntry(ProofJobStatusResponse job, Instant expiresAt) {
    }
}
