package com.veriledger.identity.controller;

import com.veriledger.common.response.ApiResponse;
import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.dto.AdminUserDetailResponse;
import com.veriledger.identity.dto.ProvisionStaffRequest;
import com.veriledger.identity.dto.ProvisionStaffResponse;
import com.veriledger.identity.dto.UpdateUserRoleRequest;
import com.veriledger.identity.dto.UpdateUserStatusRequest;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.identity.service.AdminUserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<UserResponse>>> listUsers(
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.ok(adminUserService.listUsers(role, search, page, size)));
    }

    @GetMapping("/{userId}")
    public ResponseEntity<ApiResponse<AdminUserDetailResponse>> getUserDetails(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.ok(adminUserService.getUserDetails(userId)));
    }

    @PostMapping("/provision")
    public ResponseEntity<ApiResponse<ProvisionStaffResponse>> provisionStaff(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ProvisionStaffRequest request) {
        ProvisionStaffResponse created = adminUserService.provisionStaffUser(principal.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Staff user provisioned", created));
    }

    @PatchMapping("/{userId}/role")
    public ResponseEntity<ApiResponse<UserResponse>> updateUserRole(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRoleRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                "User role updated",
                adminUserService.updateUserRole(principal.getId(), userId, request)
        ));
    }

    @PatchMapping("/{userId}/status")
    public ResponseEntity<ApiResponse<UserResponse>> updateUserStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserStatusRequest request) {
        return ResponseEntity.ok(ApiResponse.ok(
                "User status updated",
                adminUserService.updateUserStatus(principal.getId(), userId, request)
        ));
    }
}
