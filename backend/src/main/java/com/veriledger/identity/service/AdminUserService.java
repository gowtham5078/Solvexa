package com.veriledger.identity.service;

import com.veriledger.common.response.PagedResponse;
import com.veriledger.identity.dto.AdminUserDetailResponse;
import com.veriledger.identity.dto.ProvisionStaffRequest;
import com.veriledger.identity.dto.ProvisionStaffResponse;
import com.veriledger.identity.dto.UpdateUserRoleRequest;
import com.veriledger.identity.dto.UpdateUserStatusRequest;
import com.veriledger.identity.dto.UserResponse;
import com.veriledger.identity.entity.Role;

import java.util.UUID;

public interface AdminUserService {

    PagedResponse<UserResponse> listUsers(Role role, String search, int page, int size);

    AdminUserDetailResponse getUserDetails(UUID userId);

    ProvisionStaffResponse provisionStaffUser(UUID adminId, ProvisionStaffRequest request);

    UserResponse updateUserRole(UUID adminId, UUID targetUserId, UpdateUserRoleRequest request);

    UserResponse updateUserStatus(UUID adminId, UUID targetUserId, UpdateUserStatusRequest request);
}
