package com.veriledger.audit.dto;

import java.time.Instant;

public record AuditChainVerificationResponse(
        boolean valid,
        long checkedEvents,
        long latestSequence,
        String latestHash,
        Long brokenAtSequence,
        String failureReason,
        Instant verifiedAt
) {
    public static AuditChainVerificationResponse ok(long checkedEvents, long latestSequence, String latestHash) {
        return new AuditChainVerificationResponse(
                true, checkedEvents, latestSequence, latestHash, null, null, Instant.now()
        );
    }

    public static AuditChainVerificationResponse broken(
            long checkedEvents,
            long latestSequence,
            String latestHash,
            Long brokenAtSequence,
            String failureReason) {
        return new AuditChainVerificationResponse(
                false, checkedEvents, latestSequence, latestHash, brokenAtSequence, failureReason, Instant.now()
        );
    }
}
