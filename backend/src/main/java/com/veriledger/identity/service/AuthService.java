package com.veriledger.identity.service;

import com.veriledger.identity.dto.AuthResponse;
import com.veriledger.identity.dto.LoginRequest;
import com.veriledger.identity.dto.RegisterRequest;
import com.veriledger.identity.dto.UserResponse;

import java.util.UUID;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    UserResponse getCurrentUser(UUID userId);
}
