package com.veriledger.identity.dto;

import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.User;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String name,
        String email,
        Role role,
        boolean enabled,
        boolean locked,
        boolean mustChangePassword,
        Instant createdAt
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.isEnabled(),
                user.isLocked(),
                user.isMustChangePassword(),
                user.getCreatedAt()
        );
    }
}
