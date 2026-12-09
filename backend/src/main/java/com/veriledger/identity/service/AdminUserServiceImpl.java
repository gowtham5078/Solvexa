package com.veriledger.identity.service;

import com.veriledger.account.dto.AccountResponse;
import com.veriledger.account.service.AccountService;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.crypto.CryptoHashUtils;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.dto.AdminUserDetailResponse;
import com.veriledger.identity.dto.ProvisionStaffRequest;
import com.veriledger.identity.dto.ProvisionStaffResponse;
import com.veriledger.identity.dto.UpdateUserRoleRequest;
import com.veriledger.identity.dto.UpdateUserStatusRequest;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.entity.StaffInvitation;
import com.veriledger.identity.entity.User;
import com.veriledger.identity.repository.StaffInvitationRepository;
import com.veriledger.identity.repository.UserRepository;
import com.veriledger.redis.DashboardCacheInvalidator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AdminUserServiceImpl implements AdminUserService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final StaffInvitationRepository invitationRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountService accountService;
    private final AuditService auditService;
    private final DashboardCacheInvalidator cacheInvalidator;

    public AdminUserServiceImpl(
            UserRepository userRepository,
            StaffInvitationRepository invitationRepository,
            PasswordEncoder passwordEncoder,
            AccountService accountService,
            AuditService auditService,
            DashboardCacheInvalidator cacheInvalidator) {
        this.userRepository = userRepository;
        this.invitationRepository = invitationRepository;
        this.passwordEncoder = passwordEncoder;
        this.accountService = accountService;
        this.auditService = auditService;
        this.cacheInvalidator = cacheInvalidator;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<UserResponse> listUsers(Role role, String search, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String pattern = (search == null || search.isBlank())
                ? null
                : "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        org.springframework.data.jpa.domain.Specification<User> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new java.util.ArrayList<>();
            if (role != null) {
                predicates.add(cb.equal(root.get("role"), role));
            }
            if (pattern != null) {
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(root.get("email")), pattern)
                ));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        Page<UserResponse> users = userRepository.findAll(
                        spec,
                        PageRequest.of(safePage, safeSize, org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC, "createdAt")))
                .map(UserResponse::from);
        return PagedResponse.from(users);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminUserDetailResponse getUserDetails(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        List<AccountResponse> accounts = accountService.getAccountsForUser(userId);
        return new AdminUserDetailResponse(UserResponse.from(user), accounts);
    }

    @Override
    @Transactional
    public ProvisionStaffResponse provisionStaffUser(UUID adminId, ProvisionStaffRequest request) {
        if (request.role() != Role.ADMIN && request.role() != Role.AUDITOR) {
            throw new BusinessException("Staff provisioning only supports ADMIN or AUDITOR roles", HttpStatus.BAD_REQUEST);
        }
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessException("An account with this email already exists", HttpStatus.CONFLICT);
        }

        boolean useInvite = request.generateInvitationToken()
                || request.temporaryPassword() == null
                || request.temporaryPassword().isBlank();

        String encodedPassword;
        if (useInvite) {
            byte[] randomBytes = new byte[32];
            SECURE_RANDOM.nextBytes(randomBytes);
            encodedPassword = passwordEncoder.encode(Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes));
        } else {
            if (request.temporaryPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
                throw new BusinessException("Temporary password must not exceed 72 UTF-8 bytes", HttpStatus.BAD_REQUEST);
            }
            encodedPassword = passwordEncoder.encode(request.temporaryPassword());
        }

        User user = new User(
                request.name().trim(),
                normalizedEmail,
                encodedPassword,
                request.role(),
                !useInvite,
                true,
                adminId
        );
        User saved = userRepository.save(user);

        String plainInviteToken = null;
        Instant expiresAt = null;
        if (useInvite) {
            byte[] tokenBytes = new byte[24];
            SECURE_RANDOM.nextBytes(tokenBytes);
            plainInviteToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
            expiresAt = Instant.now().plus(48, ChronoUnit.HOURS);
            invitationRepository.save(new StaffInvitation(
                    saved.getId(),
                    CryptoHashUtils.sha256Hex(plainInviteToken),
                    expiresAt,
                    adminId
            ));
        }

        auditService.recordEvent(
                adminId,
                "STAFF_USER_PROVISIONED",
                "USER",
                saved.getId(),
                "prov-" + saved.getId(),
                Map.of(
                        "role", saved.getRole().name(),
                        "mode", useInvite ? "INVITATION_TOKEN" : "TEMPORARY_PASSWORD"
                )
        );
        cacheInvalidator.evictAdminDashboardAfterCommit();

        return new ProvisionStaffResponse(UserResponse.from(saved), plainInviteToken, expiresAt);
    }

    @Override
    @Transactional
    public UserResponse updateUserRole(UUID adminId, UUID targetUserId, UpdateUserRoleRequest request) {
        if (adminId.equals(targetUserId) && request.role() != Role.ADMIN) {
            throw new BusinessException("Administrators cannot demote their own account", HttpStatus.BAD_REQUEST);
        }
        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Role previousRole = target.getRole();
        if (previousRole == Role.ADMIN && request.role() != Role.ADMIN
                && userRepository.countByRoleAndEnabledTrueAndLockedFalse(Role.ADMIN) <= 1) {
            throw new BusinessException("Cannot remove the last active administrator", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        target.setRole(request.role());
        target.incrementTokenVersion();
        User saved = userRepository.save(target);

        auditService.recordEvent(
                adminId,
                "USER_ROLE_CHANGED",
                "USER",
                targetUserId,
                "role-" + UUID.randomUUID(),
                Map.of(
                        "previousRole", previousRole.name(),
                        "newRole", request.role().name(),
                        "reason", request.reason().trim()
                )
        );
        cacheInvalidator.evictAdminDashboardAfterCommit();
        return UserResponse.from(saved);
    }

    @Override
    @Transactional
    public UserResponse updateUserStatus(UUID adminId, UUID targetUserId, UpdateUserStatusRequest request) {
        if (adminId.equals(targetUserId) && (!request.enabled() || request.locked())) {
            throw new BusinessException("Administrators cannot disable or lock their own account", HttpStatus.BAD_REQUEST);
        }
        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        boolean currentlyActiveAdmin = target.getRole() == Role.ADMIN && target.isEnabled() && !target.isLocked();
        boolean becomingInactive = !request.enabled() || request.locked();
        if (currentlyActiveAdmin && becomingInactive
                && userRepository.countByRoleAndEnabledTrueAndLockedFalse(Role.ADMIN) <= 1) {
            throw new BusinessException("Cannot deactivate the last active administrator", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        target.setEnabled(request.enabled());
        target.setLocked(request.locked());
        if (!request.locked()) {
            target.resetFailedLogins();
        }
        target.incrementTokenVersion();
        User saved = userRepository.save(target);

        auditService.recordEvent(
                adminId,
                "USER_STATUS_CHANGED",
                "USER",
                targetUserId,
                "ustatus-" + UUID.randomUUID(),
                Map.of(
                        "enabled", request.enabled(),
                        "locked", request.locked(),
                        "reason", request.reason().trim()
                )
        );
        cacheInvalidator.evictAdminDashboardAfterCommit();
        return UserResponse.from(saved);
    }
}
