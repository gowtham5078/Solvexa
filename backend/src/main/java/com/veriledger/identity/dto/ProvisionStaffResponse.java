package com.veriledger.identity.dto;

import java.time.Instant;

public record ProvisionStaffResponse(
        UserResponse user,
        String invitationToken,
        Instant invitationExpiresAt
) {
}
