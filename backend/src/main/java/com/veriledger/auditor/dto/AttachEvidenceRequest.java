package com.veriledger.auditor.dto;

import com.veriledger.auditor.entity.EvidenceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AttachEvidenceRequest(
        @NotNull(message = "Evidence type is required")
        EvidenceType evidenceType,

        @NotBlank(message = "Evidence reference is required")
        @Size(max = 255, message = "Evidence reference must not exceed 255 characters")
        String evidenceReference,

        @NotBlank(message = "Evidence summary is required")
        @Size(max = 4000, message = "Summary must not exceed 4000 characters")
        String summary
) {
}
