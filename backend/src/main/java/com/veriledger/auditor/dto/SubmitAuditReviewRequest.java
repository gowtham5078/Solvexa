package com.veriledger.auditor.dto;

import com.veriledger.auditor.entity.ReviewDecision;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SubmitAuditReviewRequest(
        @NotNull(message = "Review decision is required")
        ReviewDecision decision,

        @NotBlank(message = "Findings and rationale are required")
        @Size(max = 4000, message = "Findings must not exceed 4000 characters")
        String findings
) {
}
