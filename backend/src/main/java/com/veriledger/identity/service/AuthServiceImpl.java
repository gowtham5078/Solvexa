package com.veriledger.identity.service;

import com.veriledger.audit.service.AuditService;
import com.veriledger.common.crypto.CryptoHashUtils;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.identity.dto.ActivateStaffRequest;
import com.veriledger.identity.dto.AuthResponse;
import com.veriledger.identity.dto.ChangePasswordRequest;
import com.veriledger.identity.dto.LoginRequest;
import com.veriledger.identity.dto.RegisterRequest;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.StaffInvitation;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.StaffInvitationRepository;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.identity.security.JwtService;
import com.veriledger.identity.security.TokenRevocationService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);
    private static final String DUMMY_PASSWORD_HASH =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOHiH5M0M2fYQfQvz6i9P2wU2W1pQ9sG6";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenRevocationService tokenRevocationService;
    private final StaffInvitationRepository invitationRepository;
    private final AuditService auditService;

    public AuthServiceImpl(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this(userRepository, passwordEncoder, jwtService, null, null, null);
    }

    @Autowired
    public AuthServiceImpl(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            TokenRevocationService tokenRevocationService,
            StaffInvitationRepository invitationRepository,
            AuditService auditService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenRevocationService = tokenRevocationService;
        this.invitationRepository = invitationRepository;
        this.auditService = auditService;
    }

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (request.confirmPassword() != null && !request.password().equals(request.confirmPassword())) {
            throw new BusinessException("Password and confirmation password do not match", HttpStatus.BAD_REQUEST);
        }
        validatePasswordBytes(request.password());

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessException("An account with this email already exists", HttpStatus.CONFLICT);
        }

        String encodedPassword = passwordEncoder.encode(request.password());
        User user = new User(request.name().trim(), normalizedEmail, encodedPassword, Role.CUSTOMER);
        User saved = userRepository.save(user);

        if (auditService != null) {
            auditService.recordEvent(
                    saved.getId(),
                    "CUSTOMER_REGISTERED",
                    "USER",
                    saved.getId(),
                    "reg-" + saved.getId(),
                    Map.of("role", Role.CUSTOMER.name())
            );
        }

        log.info("Registered customer user id={}", saved.getId());
        String token = jwtService.generateToken(saved);
        return AuthResponse.bearer(token, jwtService.getExpirationMs(), UserResponse.from(saved));
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCaseForUpdate(normalizedEmail)
                .or(() -> userRepository.findByEmailIgnoreCase(normalizedEmail))
                .orElse(null);

        if (user == null) {
            passwordEncoder.matches(request.password(), DUMMY_PASSWORD_HASH);
            throw new BusinessException("Invalid email or password", HttpStatus.UNAUTHORIZED);
        }

        Instant now = Instant.now();
        if (user.isLocked() || user.isTemporarilyLocked(now)) {
            throw new BusinessException("Account is locked. Contact an administrator or try again later.",
                    HttpStatus.FORBIDDEN);
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            user.recordFailedLogin(5, now, now.plusSeconds(900));
            userRepository.save(user);
            if (auditService != null && user.isTemporarilyLocked(now)) {
                auditService.recordEvent(
                        user.getId(),
                        "LOGIN_TEMP_LOCKED",
                        "USER",
                        user.getId(),
                        "lock-" + UUID.randomUUID(),
                        Map.of("attempts", user.getFailedLoginAttempts())
                );
            }
            throw new BusinessException("Invalid email or password", HttpStatus.UNAUTHORIZED);
        }

        if (!user.isEnabled()) {
            throw new BusinessException("Account is not activated or has been disabled", HttpStatus.FORBIDDEN);
        }

        if (user.getFailedLoginAttempts() > 0 || user.getLockedUntil() != null) {
            user.resetFailedLogins();
            userRepository.save(user);
        }

        log.info("Authenticated user id={} role={}", user.getId(), user.getRole());
        String token = jwtService.generateToken(user);
        return AuthResponse.bearer(token, jwtService.getExpirationMs(), UserResponse.from(user));
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserResponse.from(user);
    }

    @Override
    @Transactional
    public void logout(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            return;
        }
        String token = authorizationHeader.substring("Bearer ".length()).trim();
        if (token.isEmpty()) {
            return;
        }
        try {
            Claims claims = jwtService.parseClaims(token);
            if (tokenRevocationService != null) {
                tokenRevocationService.revokeToken(jwtService.extractJti(claims), jwtService.extractExpiration(claims));
            }
            UUID userId = jwtService.extractUserId(claims);
            userRepository.findById(userId).ifPresent(user -> {
                user.incrementTokenVersion();
                userRepository.save(user);
                if (auditService != null) {
                    auditService.recordEvent(
                            user.getId(),
                            "USER_LOGOUT",
                            "USER",
                            user.getId(),
                            "logout-" + UUID.randomUUID(),
                            Map.of("role", user.getRole().name())
                    );
                }
            });
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Ignoring malformed JWT during logout: {}", ex.getMessage());
        }
    }

    @Override
    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BusinessException("Current password is incorrect", HttpStatus.BAD_REQUEST);
        }
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new BusinessException("New password and confirmation do not match", HttpStatus.BAD_REQUEST);
        }
        validatePasswordBytes(request.newPassword());

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        user.incrementTokenVersion();
        userRepository.save(user);

        if (auditService != null) {
            auditService.recordEvent(
                    userId,
                    "USER_PASSWORD_CHANGED",
                    "USER",
                    userId,
                    "pwd-" + UUID.randomUUID(),
                    Map.of("role", user.getRole().name())
            );
        }
    }

    @Override
    @Transactional
    public AuthResponse activateStaffAccount(ActivateStaffRequest request) {
        if (invitationRepository == null) {
            throw new BusinessException("Staff activation service unavailable", HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (!request.password().equals(request.confirmPassword())) {
            throw new BusinessException("Password and confirmation do not match", HttpStatus.BAD_REQUEST);
        }
        validatePasswordBytes(request.password());

        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        String tokenHash = CryptoHashUtils.sha256Hex(request.invitationToken().trim());
        StaffInvitation invitation = invitationRepository.findByTokenHashForUpdate(tokenHash)
                .or(() -> invitationRepository.findByTokenHash(tokenHash))
                .orElseThrow(() -> new BusinessException("Invalid or expired invitation token", HttpStatus.BAD_REQUEST));

        if (invitation.getAcceptedAt() != null) {
            throw new BusinessException("Invitation has already been used", HttpStatus.CONFLICT);
        }
        if (Instant.now().isAfter(invitation.getExpiresAt())) {
            throw new BusinessException("Invitation token has expired", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        User user = userRepository.findById(invitation.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Invited user not found"));
        if (!user.getEmail().equalsIgnoreCase(normalizedEmail)) {
            throw new BusinessException("Invitation does not match provided email", HttpStatus.FORBIDDEN);
        }
        if (user.isLocked()) {
            throw new BusinessException("Account is locked", HttpStatus.FORBIDDEN);
        }

        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setEnabled(true);
        user.setMustChangePassword(false);
        userRepository.save(user);

        invitation.markAccepted(Instant.now());
        invitationRepository.save(invitation);

        if (auditService != null) {
            auditService.recordEvent(
                    user.getId(),
                    "STAFF_ACCOUNT_ACTIVATED",
                    "USER",
                    user.getId(),
                    "act-" + invitation.getId(),
                    Map.of("role", user.getRole().name())
            );
        }

        String jwt = jwtService.generateToken(user);
        return AuthResponse.bearer(jwt, jwtService.getExpirationMs(), UserResponse.from(user));
    }

    private void validatePasswordBytes(String password) {
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException("Password must not exceed 72 UTF-8 bytes", HttpStatus.BAD_REQUEST);
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isUpperCase(c)) {
                hasUpper = true;
            } else if (Character.isLowerCase(c)) {
                hasLower = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            } else if (!Character.isWhitespace(c)) {
                hasSpecial = true;
            }
        }
        if (password.length() < 8 || !hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            throw new BusinessException(
                    "Password must be at least 8 characters and include uppercase, lowercase, number, and special character",
                    HttpStatus.BAD_REQUEST
            );
        }
    }
}
