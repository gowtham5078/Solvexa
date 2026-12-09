import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import {
  activateStaffAccount,
  fetchCurrentUser,
  loginUser,
  logoutUser,
  registerUser,
  setUnauthorizedHandler,
  TOKEN_STORAGE_KEY,
} from '../api/client';
import type { AuthResponse, UserResponse } from '../types/api';

interface AuthContextValue {
  user: UserResponse | null;
  token: string | null;
  loading: boolean;
  login: (email: string, password: string) => Promise<UserResponse>;
  register: (
    name: string,
    email: string,
    password: string,
    confirmPassword?: string,
  ) => Promise<UserResponse>;
  activateStaff?: (payload: {
    email: string;
    invitationToken: string;
    password: string;
    confirmPassword: string;
  }) => Promise<UserResponse>;
  refreshProfile?: () => Promise<UserResponse>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [token, setToken] = useState<string | null>(() => localStorage.getItem(TOKEN_STORAGE_KEY));
  const [loading, setLoading] = useState<boolean>(() => Boolean(localStorage.getItem(TOKEN_STORAGE_KEY)));
  const skipNextFetchRef = useRef(false);

  const clearSession = useCallback(() => {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
    setToken(null);
    setUser(null);
  }, []);

  useEffect(() => {
    if (!token) {
      setLoading(false);
      return;
    }
    if (skipNextFetchRef.current) {
      skipNextFetchRef.current = false;
      setLoading(false);
      return;
    }

    let active = true;
    fetchCurrentUser()
      .then((profile) => {
        if (active) {
          setUser(profile);
        }
      })
      .catch(() => {
        if (active) {
          clearSession();
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, [token, clearSession]);

  const applyAuth = useCallback((auth: AuthResponse): UserResponse => {
    skipNextFetchRef.current = true;
    localStorage.setItem(TOKEN_STORAGE_KEY, auth.accessToken);
    setToken(auth.accessToken);
    setUser(auth.user);
    return auth.user;
  }, []);

  const login = useCallback(
    async (email: string, password: string) => {
      const auth = await loginUser({ email, password });
      return applyAuth(auth);
    },
    [applyAuth],
  );

  const register = useCallback(
    async (name: string, email: string, password: string, confirmPassword?: string) => {
      const auth = await registerUser({ name, email, password, confirmPassword });
      return applyAuth(auth);
    },
    [applyAuth],
  );

  const activateStaff = useCallback(
    async (payload: {
      email: string;
      invitationToken: string;
      password: string;
      confirmPassword: string;
    }) => {
      const auth = await activateStaffAccount(payload);
      return applyAuth(auth);
    },
    [applyAuth],
  );

  const refreshProfile = useCallback(async () => {
    const profile = await fetchCurrentUser();
    setUser(profile);
    return profile;
  }, []);

  const logout = useCallback(async () => {
    const currentToken = localStorage.getItem(TOKEN_STORAGE_KEY);
    if (currentToken) {
      try {
        await logoutUser();
      } catch {
        // Proceed with local session clearance even if token already expired
      }
    }
    clearSession();
  }, [clearSession]);

  useEffect(() => {
    setUnauthorizedHandler(clearSession);
    return () => setUnauthorizedHandler(null);
  }, [clearSession]);

  return (
    <AuthContext.Provider
      value={{ user, token, loading, login, register, activateStaff, refreshProfile, logout }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within AuthProvider');
  }
  return ctx;
}

export function useOptionalAuth(): AuthContextValue | null {
  return useContext(AuthContext) ?? null;
}
