package com.veriledger.identity.dto;

import com.veriledger.identity.entity.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProvisionStaffRequest(
        @NotBlank(message = "Name is required")
        @Size(min = 2, max = 100, message = "Name must be between 2 and 100 characters")
        String name,

        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @NotNull(message = "Role is required")
        Role role,

        @Size(min = 8, max = 72, message = "Temporary password must be between 8 and 72 characters")
        String temporaryPassword,

        boolean generateInvitationToken
) {
}
