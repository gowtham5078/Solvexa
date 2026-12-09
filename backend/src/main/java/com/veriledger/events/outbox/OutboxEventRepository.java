package com.veriledger.events.outbox;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT o FROM OutboxEvent o
            WHERE o.status = :status
              AND o.nextAttemptAt <= :now
              AND (o.claimedUntil IS NULL OR o.claimedUntil <= :now)
            ORDER BY o.createdAt ASC
            """)
    List<OutboxEvent> findDueEventsForUpdate(
            @Param("status") OutboxStatus status,
            @Param("now") Instant now,
            Pageable pageable
    );

    List<OutboxEvent> findAllByAggregateIdOrderByCreatedAtAsc(UUID aggregateId);

    long countByStatus(OutboxStatus status);
}
