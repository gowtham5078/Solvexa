package com.veriledger.identity.service;

import com.veriledger.identity.dto.ActivateStaffRequest;
import com.veriledger.identity.dto.AuthResponse;
import com.veriledger.identity.dto.ChangePasswordRequest;
import com.veriledger.identity.dto.LoginRequest;
import com.veriledger.identity.dto.RegisterRequest;
import com.veriledger.identity.dto.UserResponse;

import java.util.UUID;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    UserResponse getCurrentUser(UUID userId);

    void logout(String authorizationHeader);

    void changePassword(UUID userId, ChangePasswordRequest request);

    AuthResponse activateStaffAccount(ActivateStaffRequest request);
}
