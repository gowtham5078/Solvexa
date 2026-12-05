package com.veriledger.transaction.repository;

import com.veriledger.transaction.entity.FinancialTransaction;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<FinancialTransaction, UUID> {

    Optional<FinancialTransaction> findByIdempotencyKey(String idempotencyKey);

    @EntityGraph(attributePaths = "initiatedBy")
    List<FinancialTransaction> findAllByIdInOrderByCreatedAtDesc(Collection<UUID> ids);

    @EntityGraph(attributePaths = "initiatedBy")
    List<FinancialTransaction> findAllByOrderByCreatedAtDesc();
}
