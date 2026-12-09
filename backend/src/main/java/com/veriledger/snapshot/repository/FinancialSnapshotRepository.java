package com.veriledger.snapshot.repository;

import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialSnapshotRepository extends JpaRepository<FinancialSnapshot, UUID> {

    List<FinancialSnapshot> findAllByOrderByCreatedAtDesc();

    List<FinancialSnapshot> findAllByCurrencyOrderByCreatedAtDesc(String currency);

    Optional<FinancialSnapshot> findFirstByCurrencyAndStatusOrderByCreatedAtDesc(String currency, SnapshotStatus status);
}
