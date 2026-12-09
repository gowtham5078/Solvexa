package com.veriledger.snapshot.dto;

import jakarta.validation.constraints.Size;

import java.util.UUID;

public record GenerateSnapshotRequest(
        @Size(min = 3, max = 3, message = "Currency must be a 3-letter ISO code")
        String currency,

        UUID supersedesSnapshotId,

        @Size(max = 255, message = "Creation reason must not exceed 255 characters")
        String reason
) {
}
