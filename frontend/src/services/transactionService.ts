import type {
  ApiResponse,
  CustomerTransactionSummaryResponse,
  PagedResponse,
  TransactionResponse,
  TransactionStatus,
  TransactionType,
} from '../types/api';
import { apiClient } from './api';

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

export async function fetchMyTransactionsPaged(params?: {
  accountId?: string;
  type?: TransactionType | '';
  status?: TransactionStatus | '';
  search?: string;
  page?: number;
  size?: number;
}): Promise<PagedResponse<TransactionResponse>> {
  const qs = new URLSearchParams();
  if (params?.accountId) qs.set('accountId', params.accountId);
  if (params?.type) qs.set('type', params.type);
  if (params?.status) qs.set('status', params.status);
  if (params?.search) qs.set('search', params.search);
  qs.set('page', String(params?.page ?? 0));
  qs.set('size', String(params?.size ?? 15));
  const response = await apiClient.get<ApiResponse<PagedResponse<TransactionResponse>>>(
    `/api/v1/transactions/me/paged?${qs.toString()}`,
  );
  return response.data.data;
}

export async function fetchCustomerSummary(months = 6): Promise<CustomerTransactionSummaryResponse> {
  const response = await apiClient.get<ApiResponse<CustomerTransactionSummaryResponse>>(
    `/api/v1/transactions/me/summary?months=${months}`,
  );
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

export async function fetchAllTransactionsPagedAdmin(params?: {
  type?: TransactionType | '';
  status?: TransactionStatus | '';
  search?: string;
  page?: number;
  size?: number;
}): Promise<PagedResponse<TransactionResponse>> {
  const qs = new URLSearchParams();
  if (params?.type) qs.set('type', params.type);
  if (params?.status) qs.set('status', params.status);
  if (params?.search) qs.set('search', params.search);
  qs.set('page', String(params?.page ?? 0));
  qs.set('size', String(params?.size ?? 20));
  const response = await apiClient.get<ApiResponse<PagedResponse<TransactionResponse>>>(
    `/api/v1/admin/transactions/paged?${qs.toString()}`,
  );
  return response.data.data;
}
