package com.veriledger.audit.service;

import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.common.metrics.VeriLedgerMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@ConditionalOnProperty(name = "app.audit.verification-enabled", havingValue = "true", matchIfMissing = true)
public class AuditChainVerificationScheduler {

    private static final Logger log = LoggerFactory.getLogger(AuditChainVerificationScheduler.class);

    private final AuditService auditService;
    private final VeriLedgerMetrics metrics;
    private volatile AuditChainVerificationResponse lastVerification;

    @Autowired
    public AuditChainVerificationScheduler(AuditService auditService, VeriLedgerMetrics metrics) {
        this.auditService = auditService;
        this.metrics = metrics;
    }

    public AuditChainVerificationScheduler(AuditService auditService) {
        this(auditService, null);
    }

    @Scheduled(fixedDelayString = "${app.audit.verification-interval-ms:300000}")
    public void verifyAuditChainPeriodically() {
        AuditChainVerificationResponse result = auditService.verifyHashChain();
        this.lastVerification = result;
        if (metrics != null) {
            metrics.recordAuditChainVerification(result.valid(), result.checkedEvents());
        }
        if (!result.valid()) {
            log.error("SECURITY ALERT: Audit hash chain verification failed at sequence {}: {}",
                    result.brokenAtSequence(), result.failureReason());
        } else {
            log.debug("Periodic audit hash chain verification passed ({} events, latestSequence={})",
                    result.checkedEvents(), result.latestSequence());
        }
    }

    public Optional<AuditChainVerificationResponse> getLastVerification() {
        return Optional.ofNullable(lastVerification);
    }
}
