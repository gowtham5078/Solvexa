package com.veriledger.snapshot.service;

import com.veriledger.identity.entity.Role;
import com.veriledger.snapshot.dto.GenerateSnapshotRequest;
import com.veriledger.snapshot.dto.PopulationCompletenessReport;
import com.veriledger.snapshot.dto.SnapshotResponse;

import java.util.List;
import java.util.UUID;

public interface SnapshotService {

    SnapshotResponse generateSnapshot(UUID actorUserId, GenerateSnapshotRequest request);

    SnapshotResponse getSnapshotById(UUID snapshotId);

    SnapshotResponse getSnapshotByIdForPrincipal(UUID snapshotId, UUID requesterId, Role requesterRole);

    List<SnapshotResponse> listSnapshots(String currency);

    List<SnapshotResponse> listSnapshotsForPrincipal(String currency, UUID requesterId, Role requesterRole);

    PopulationCompletenessReport getPopulationCompleteness(UUID snapshotId);

    PopulationCompletenessReport getPopulationCompletenessForPrincipal(UUID snapshotId, UUID requesterId, Role requesterRole);

    void rejectSnapshotUpdate(UUID snapshotId);

    void rejectSnapshotDeletion(UUID snapshotId);
}
