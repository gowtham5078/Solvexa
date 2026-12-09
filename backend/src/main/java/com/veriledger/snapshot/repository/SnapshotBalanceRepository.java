package com.veriledger.snapshot.repository;

import com.veriledger.snapshot.entity.SnapshotBalance;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SnapshotBalanceRepository extends JpaRepository<SnapshotBalance, UUID> {

    @EntityGraph(attributePaths = {"account", "ledgerAccount"})
    List<SnapshotBalance> findAllBySnapshotIdOrderByAccountNumberAsc(UUID snapshotId);

    long countBySnapshotId(UUID snapshotId);
}
