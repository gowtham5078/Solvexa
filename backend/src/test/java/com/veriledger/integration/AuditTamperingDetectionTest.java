package com.veriledger.integration;

import com.veriledger.audit.dto.AuditChainVerificationResponse;
import com.veriledger.audit.service.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Simulates a privileged DBA bypassing database triggers to modify, delete,
 * or reorder {@code audit_events}, proving the SHA-256 hash chain detects every tamper mode.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:veriledger_tamper_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "app.audit.verification-enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AuditTamperingDetectionTest {

    @Autowired
    private AuditService auditService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void detectsModifiedAuditEventEvenWhenTriggersBypassed() {
        seedThreeEvents();
        assertThat(auditService.verifyHashChain().valid()).isTrue();

        // Simulate rogue DBA dropping immutability trigger and tampering with event 2
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_audit_events_immutable");
        jdbcTemplate.update("UPDATE audit_events SET action = 'FORGED_ACTION' WHERE sequence_number = 2");

        AuditChainVerificationResponse result = auditService.verifyHashChain();
        assertThat(result.valid()).isFalse();
        assertThat(result.brokenAtSequence()).isEqualTo(2L);
        assertThat(result.failureReason()).contains("Event hash mismatch");
    }

    @Test
    void detectsDeletedAuditEventEvenWhenTriggersBypassed() {
        seedThreeEvents();

        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_audit_events_immutable");
        jdbcTemplate.update("DELETE FROM audit_events WHERE sequence_number = 2");

        AuditChainVerificationResponse result = auditService.verifyHashChain();
        assertThat(result.valid()).isFalse();
        assertThat(result.brokenAtSequence()).isEqualTo(2L);
        assertThat(result.failureReason()).contains("Sequence gap");
    }

    @Test
    void detectsReorderedAuditEventsEvenWhenTriggersBypassed() {
        seedThreeEvents();

        jdbcTemplate.execute("DROP TRIGGER IF EXISTS trg_audit_events_immutable");
        // Swap sequence numbers 1 and 2 via temporary value
        jdbcTemplate.update("UPDATE audit_events SET sequence_number = 999 WHERE sequence_number = 1");
        jdbcTemplate.update("UPDATE audit_events SET sequence_number = 1 WHERE sequence_number = 2");
        jdbcTemplate.update("UPDATE audit_events SET sequence_number = 2 WHERE sequence_number = 999");

        AuditChainVerificationResponse result = auditService.verifyHashChain();
        assertThat(result.valid()).isFalse();
        assertThat(result.brokenAtSequence()).isEqualTo(1L);
    }

    private void seedThreeEvents() {
        auditService.recordEvent(null, "EVT_ONE", "TEST", UUID.randomUUID(), "corr-1", Map.of("step", 1));
        auditService.recordEvent(null, "EVT_TWO", "TEST", UUID.randomUUID(), "corr-2", Map.of("step", 2));
        auditService.recordEvent(null, "EVT_THREE", "TEST", UUID.randomUUID(), "corr-3", Map.of("step", 3));
    }
}
