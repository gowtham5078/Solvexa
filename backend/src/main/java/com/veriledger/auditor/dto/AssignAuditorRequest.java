package com.veriledger.auditor.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AssignAuditorRequest(
        @NotNull(message = "Snapshot ID is required")
        UUID snapshotId,

        @NotNull(message = "Auditor user ID is required")
        UUID auditorId
) {
}
