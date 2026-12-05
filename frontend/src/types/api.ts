export interface ApiResponse<T> {
  success: boolean;
  message: string;
  data: T;
  timestamp: string;
}

export interface ApiError {
  status: number;
  error: string;
  message: string;
  path: string;
  timestamp: string;
  validationErrors?: Record<string, string>;
}

export interface HealthStatus {
  service: string;
  status: string;
  milestone: string;
}

export type Role = 'CUSTOMER' | 'ADMIN' | 'AUDITOR';

export interface UserResponse {
  id: string;
  name: string;
  email: string;
  role: Role;
  createdAt: string;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresInMs: number;
  user: UserResponse;
}

export type AccountStatus = 'ACTIVE' | 'FROZEN' | 'CLOSED';

export interface AccountResponse {
  id: string;
  userId: string;
  ownerName: string;
  ownerEmail: string;
  accountNumber: string;
  currency: string;
  status: AccountStatus;
  ledgerAccountId: string | null;
  createdAt: string;
}

export type TransactionType = 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER';
export type TransactionStatus = 'PENDING' | 'COMPLETED' | 'FAILED';

export interface TransactionResponse {
  id: string;
  transactionType: TransactionType;
  status: TransactionStatus;
  amountMinor: number;
  currency: string;
  idempotencyKey: string;
  initiatedByUserId: string;
  sourceAccountId: string | null;
  sourceAccountNumber: string | null;
  destinationAccountId: string | null;
  destinationAccountNumber: string | null;
  idempotentReplay: boolean;
  createdAt: string;
}
