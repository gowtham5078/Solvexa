import axios, { AxiosError } from 'axios';
import type {
  AccountResponse,
  ApiError,
  ApiResponse,
  AuthResponse,
  HealthStatus,
  TransactionResponse,
  UserResponse,
} from '../types/api';

export const TOKEN_STORAGE_KEY = 'veriledger_access_token';

const baseURL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

export const apiClient = axios.create({
  baseURL,
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 10000,
});

apiClient.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY);
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export function extractApiErrorMessage(err: unknown, fallback = 'Request failed'): string {
  if (axios.isAxiosError(err)) {
    const axiosErr = err as AxiosError<ApiError>;
    const apiErr = axiosErr.response?.data;
    if (apiErr?.validationErrors && Object.keys(apiErr.validationErrors).length > 0) {
      return Object.entries(apiErr.validationErrors)
        .map(([field, msg]) => `${field}: ${msg}`)
        .join(' | ');
    }
    if (apiErr?.message) {
      return apiErr.message;
    }
  }
  return fallback;
}

export async function fetchHealthStatus(): Promise<ApiResponse<HealthStatus>> {
  const response = await apiClient.get<ApiResponse<HealthStatus>>('/api/v1/health');
  return response.data;
}

export async function registerUser(payload: {
  name: string;
  email: string;
  password: string;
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

export async function fetchAllAccountsAdmin(): Promise<AccountResponse[]> {
  const response = await apiClient.get<ApiResponse<AccountResponse[]>>('/api/v1/admin/accounts');
  return response.data.data;
}

export async function depositFunds(
  payload: { accountId: string; amountMinor: number; currency: string },
  idempotencyKey: string,
): Promise<TransactionResponse> {
  const response = await apiClient.post<ApiResponse<TransactionResponse>>(
    '/api/v1/transactions/deposit',
    payload,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data.data;
}

export async function withdrawFunds(
  payload: { accountId: string; amountMinor: number; currency: string },
  idempotencyKey: string,
): Promise<TransactionResponse> {
  const response = await apiClient.post<ApiResponse<TransactionResponse>>(
    '/api/v1/transactions/withdraw',
    payload,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data.data;
}

export async function transferFunds(
  payload: {
    sourceAccountId: string;
    destinationAccountNumber: string;
    amountMinor: number;
    currency: string;
  },
  idempotencyKey: string,
): Promise<TransactionResponse> {
  const response = await apiClient.post<ApiResponse<TransactionResponse>>(
    '/api/v1/transactions/transfer',
    payload,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  );
  return response.data.data;
}

export async function fetchMyTransactions(): Promise<TransactionResponse[]> {
  const response = await apiClient.get<ApiResponse<TransactionResponse[]>>('/api/v1/transactions/me');
  return response.data.data;
}

export async function fetchAccountTransactions(accountId: string): Promise<TransactionResponse[]> {
  const response = await apiClient.get<ApiResponse<TransactionResponse[]>>(
    `/api/v1/transactions/account/${accountId}`,
  );
  return response.data.data;
}

export async function fetchAllTransactionsAdmin(): Promise<TransactionResponse[]> {
  const response = await apiClient.get<ApiResponse<TransactionResponse[]>>('/api/v1/admin/transactions');
  return response.data.data;
}
