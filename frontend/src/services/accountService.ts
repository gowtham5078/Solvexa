import type {
  AccountBalanceResponse,
  AccountResponse,
  AccountStatementResponse,
  AccountStatus,
  AdminAnalyticsResponse,
  AdminUserDetailResponse,
  ApiResponse,
  AuditChainVerificationResponse,
  AuthResponse,
  HealthStatus,
  PagedResponse,
  ProvisionStaffRequest,
  ProvisionStaffResponse,
  ReconciliationReportResponse,
  Role,
  SystemHealthResponse,
  UserResponse,
} from '../types/api';
import { apiClient } from './api';

export async function fetchHealthStatus(): Promise<ApiResponse<HealthStatus>> {
  const response = await apiClient.get<ApiResponse<HealthStatus>>('/api/v1/health');
  return response.data;
}

export async function registerUser(payload: {
  name: string;
  email: string;
  password: string;
  confirmPassword?: string;
}): Promise<AuthResponse> {
  const response = await apiClient.post<ApiResponse<AuthResponse>>('/api/v1/auth/register', payload);
  return response.data.data;
}

export async function loginUser(payload: {
  email: string;
  password: string;
}): Promise<AuthResponse> {
  const response = await apiClient.post<ApiResponse<AuthResponse>>('/api/v1/auth/login', payload);
  return response.data.data;
}

export async function logoutUser(): Promise<void> {
  await apiClient.post('/api/v1/auth/logout');
}

export async function activateStaffAccount(payload: {
  email: string;
  invitationToken: string;
  password: string;
  confirmPassword: string;
}): Promise<AuthResponse> {
  const response = await apiClient.post<ApiResponse<AuthResponse>>('/api/v1/auth/activate', payload);
  return response.data.data;
}

export async function changePassword(payload: {
  currentPassword: string;
  newPassword: string;
  confirmPassword: string;
}): Promise<void> {
  await apiClient.post('/api/v1/auth/change-password', payload);
}

export async function fetchCurrentUser(): Promise<UserResponse> {
  const response = await apiClient.get<ApiResponse<UserResponse>>('/api/v1/auth/me');
  return response.data.data;
}

export async function createAccount(currency = 'INR'): Promise<AccountResponse> {
  const response = await apiClient.post<ApiResponse<AccountResponse>>('/api/v1/accounts', { currency });
  return response.data.data;
}

export async function fetchMyAccounts(): Promise<AccountResponse[]> {
  const response = await apiClient.get<ApiResponse<AccountResponse[]>>('/api/v1/accounts/me');
  return response.data.data;
}

export async function fetchAccountById(accountId: string): Promise<AccountResponse> {
  const response = await apiClient.get<ApiResponse<AccountResponse>>(`/api/v1/accounts/${accountId}`);
  return response.data.data;
}

export async function fetchAccountStatement(
  accountId: string,
  from?: string,
  to?: string,
): Promise<AccountStatementResponse> {
  const params = new URLSearchParams();
  if (from) params.set('from', from);
  if (to) params.set('to', to);
  const query = params.toString() ? `?${params.toString()}` : '';
  const response = await apiClient.get<ApiResponse<AccountStatementResponse>>(
    `/api/v1/accounts/${accountId}/statement${query}`,
  );
  return response.data.data;
}

export async function fetchAllAccountsAdmin(): Promise<AccountResponse[]> {
  const response = await apiClient.get<ApiResponse<AccountResponse[]>>('/api/v1/admin/accounts');
  return response.data.data;
}

export async function updateAccountStatusAdmin(
  accountId: string,
  status: AccountStatus,
  reason: string,
): Promise<AccountResponse> {
  const response = await apiClient.patch<ApiResponse<AccountResponse>>(
    `/api/v1/admin/accounts/${accountId}/status`,
    { status, reason },
  );
  return response.data.data;
}

export async function fetchAccountBalance(accountId: string): Promise<AccountBalanceResponse> {
  const response = await apiClient.get<ApiResponse<AccountBalanceResponse>>(
    `/api/v1/ledger/accounts/${accountId}/balance`,
  );
  return response.data.data;
}

export async function fetchReconciliationReport(currency = 'INR'): Promise<ReconciliationReportResponse> {
  const response = await apiClient.get<ApiResponse<ReconciliationReportResponse>>(
    `/api/v1/admin/ledger/reconcile?currency=${encodeURIComponent(currency)}`,
  );
  return response.data.data;
}

export async function verifyAuditChain(): Promise<AuditChainVerificationResponse> {
  const response = await apiClient.get<ApiResponse<AuditChainVerificationResponse>>('/api/v1/audit/verify');
  return response.data.data;
}

export async function fetchUsersAdmin(params?: {
  role?: Role | '';
  search?: string;
  page?: number;
  size?: number;
}): Promise<PagedResponse<UserResponse>> {
  const qs = new URLSearchParams();
  if (params?.role) qs.set('role', params.role);
  if (params?.search) qs.set('search', params.search);
  qs.set('page', String(params?.page ?? 0));
  qs.set('size', String(params?.size ?? 20));
  const response = await apiClient.get<ApiResponse<PagedResponse<UserResponse>>>(
    `/api/v1/admin/users?${qs.toString()}`,
  );
  return response.data.data;
}

export async function fetchUserDetailsAdmin(userId: string): Promise<AdminUserDetailResponse> {
  const response = await apiClient.get<ApiResponse<AdminUserDetailResponse>>(`/api/v1/admin/users/${userId}`);
  return response.data.data;
}

export async function provisionStaffUserAdmin(payload: ProvisionStaffRequest): Promise<ProvisionStaffResponse> {
  const response = await apiClient.post<ApiResponse<ProvisionStaffResponse>>(
    '/api/v1/admin/users/provision',
    payload,
  );
  return response.data.data;
}

export async function updateUserRoleAdmin(
  userId: string,
  role: Role,
  reason: string,
): Promise<UserResponse> {
  const response = await apiClient.patch<ApiResponse<UserResponse>>(
    `/api/v1/admin/users/${userId}/role`,
    { role, reason },
  );
  return response.data.data;
}

export async function updateUserStatusAdmin(
  userId: string,
  enabled: boolean,
  locked: boolean,
  reason: string,
): Promise<UserResponse> {
  const response = await apiClient.patch<ApiResponse<UserResponse>>(
    `/api/v1/admin/users/${userId}/status`,
    { enabled, locked, reason },
  );
  return response.data.data;
}

export async function fetchAdminAnalytics(currency = 'INR', days = 14): Promise<AdminAnalyticsResponse> {
  const response = await apiClient.get<ApiResponse<AdminAnalyticsResponse>>(
    `/api/v1/admin/analytics?currency=${encodeURIComponent(currency)}&days=${days}`,
  );
  return response.data.data;
}

export async function fetchAdminSystemHealth(): Promise<SystemHealthResponse> {
  const response = await apiClient.get<ApiResponse<SystemHealthResponse>>('/api/v1/admin/system-health');
  return response.data.data;
}
