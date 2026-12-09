package com.veriledger.transaction.repository;

import com.veriledger.transaction.entity.FinancialTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<FinancialTransaction, UUID>, JpaSpecificationExecutor<FinancialTransaction> {

    @Override
    @EntityGraph(attributePaths = "initiatedBy")
    Page<FinancialTransaction> findAll(Specification<FinancialTransaction> spec, Pageable pageable);

    Optional<FinancialTransaction> findByIdempotencyKey(String idempotencyKey);

    boolean existsByReversedTransactionId(UUID reversedTransactionId);

    Optional<FinancialTransaction> findByReversedTransactionId(UUID reversedTransactionId);

    Optional<FinancialTransaction> findByCorrectedFromTransactionId(UUID correctedFromTransactionId);

    @EntityGraph(attributePaths = "initiatedBy")
    List<FinancialTransaction> findAllByIdInOrderByCreatedAtDesc(Collection<UUID> ids);

    @EntityGraph(attributePaths = "initiatedBy")
    List<FinancialTransaction> findAllByOrderByCreatedAtDesc();

    long countByStatus(com.veriledger.transaction.entity.TransactionStatus status);
}
