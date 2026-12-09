import axios, { AxiosError } from 'axios';
import type { ApiError } from '../types/api';

export const TOKEN_STORAGE_KEY = 'veriledger_access_token';

const baseURL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

let unauthorizedHandler: (() => void) | null = null;

export function setUnauthorizedHandler(handler: (() => void) | null) {
  unauthorizedHandler = handler;
}

export const apiClient = axios.create({
  baseURL,
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 30000,
});

apiClient.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY);
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

apiClient.interceptors.response.use(
  (response) => response,
  (error: AxiosError) => {
    if (error.response?.status === 401 && unauthorizedHandler) {
      unauthorizedHandler();
    }
    return Promise.reject(error);
  },
);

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
