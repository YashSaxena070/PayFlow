import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api, isApiError, onUnauthorized, setAuthToken } from '../lib/api';
import type { AuthResponse, Session } from '../lib/types';
import { useToast } from './toast';

type Status = 'loading' | 'authenticated' | 'anonymous' | 'unreachable';

interface AuthContextValue {
  status: Status;
  session: Session | null;
  expiresAt: string | null;
  login: (email: string, password: string, otp?: string) => Promise<void>;
  register: (input: { businessName: string; fullName: string; email: string; password: string; countryCode?: string }) => Promise<void>;
  logout: (reason?: 'manual' | 'expired') => void;
  switchMerchant: (merchantId: string) => Promise<void>;
  changePassword: (currentPassword: string, newPassword: string) => Promise<void>;
  reload: () => Promise<void>;
  can: (permission: string) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

const STORAGE_KEY = 'fluxpay.auth';
const LEGACY_KEYS = ['fluxpay_token', 'fluxpay_session'];
const MAX_TIMEOUT = 2_147_000_000;

interface StoredAuth {
  token: string;
  expiresAt: string;
}

function readStored(): StoredAuth | null {
  try {
    for (const key of LEGACY_KEYS) localStorage.removeItem(key);
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as StoredAuth;
    if (!parsed.token || !parsed.expiresAt || new Date(parsed.expiresAt).getTime() <= Date.now()) {
      localStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

function writeStored(value: StoredAuth | null) {
  try {
    if (value) localStorage.setItem(STORAGE_KEY, JSON.stringify(value));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    /* storage unavailable: the session lasts for this tab only */
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [status, setStatus] = useState<Status>('loading');
  const [session, setSession] = useState<Session | null>(null);
  const [expiresAt, setExpiresAt] = useState<string | null>(null);
  const tokenRef = useRef<string | null>(null);

  const clear = useCallback(() => {
    tokenRef.current = null;
    setAuthToken(null);
    setSession(null);
    setExpiresAt(null);
    setStatus('anonymous');
    queryClient.clear();
  }, [queryClient]);

  const logout = useCallback(
    (reason: 'manual' | 'expired' = 'manual') => {
      const wasSignedIn = tokenRef.current !== null;
      writeStored(null);
      clear();
      if (reason === 'expired' && wasSignedIn) toast.info('Your session has ended', 'Sign in again to continue.');
    },
    [clear, toast],
  );

  const adopt = useCallback(
    (response: AuthResponse) => {
      const previousMerchant = session?.merchant.id;
      tokenRef.current = response.token;
      setAuthToken(response.token);
      writeStored({ token: response.token, expiresAt: response.expiresAt });
      if (previousMerchant && previousMerchant !== response.session.merchant.id) queryClient.clear();
      setSession(response.session);
      setExpiresAt(response.expiresAt);
      setStatus('authenticated');
    },
    [queryClient, session?.merchant.id],
  );

  const loadFromStorage = useCallback(async () => {
    const stored = readStored();
    if (!stored) {
      clear();
      return;
    }
    tokenRef.current = stored.token;
    setAuthToken(stored.token);
    setExpiresAt(stored.expiresAt);
    try {
      const me = await api.auth.me();
      setSession(me);
      setStatus('authenticated');
    } catch (error) {
      if (isApiError(error) && (error.status === 401 || error.status === 403)) {
        writeStored(null);
        clear();
      } else {
        setStatus('unreachable');
      }
    }
  }, [clear]);

  useEffect(() => {
    void loadFromStorage();
  }, [loadFromStorage]);

  // Sign out everywhere when the API rejects the token.
  useEffect(() => {
    onUnauthorized(() => logout('expired'));
    return () => onUnauthorized(null);
  }, [logout]);

  // Sign out when the token expires.
  useEffect(() => {
    if (!expiresAt || status !== 'authenticated') return;
    const delay = Math.min(MAX_TIMEOUT, new Date(expiresAt).getTime() - Date.now());
    const id = window.setTimeout(() => logout('expired'), Math.max(0, delay));
    return () => window.clearTimeout(id);
  }, [expiresAt, status, logout]);

  // Follow sign-in, sign-out and merchant switches made in other tabs.
  useEffect(() => {
    const onStorage = (event: StorageEvent) => {
      if (event.key !== STORAGE_KEY) return;
      if (!event.newValue) {
        if (tokenRef.current) clear();
      } else {
        queryClient.clear();
        void loadFromStorage();
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [clear, loadFromStorage, queryClient]);

  const value = useMemo<AuthContextValue>(
    () => ({
      status,
      session,
      expiresAt,
      login: async (email, password, otp) => adopt(await api.auth.login(email, password, otp)),
      register: async (input) => adopt(await api.auth.register(input)),
      logout,
      switchMerchant: async (merchantId) => {
        const response = await api.auth.switchMerchant(merchantId);
        queryClient.clear();
        adopt(response);
      },
      changePassword: async (currentPassword, newPassword) => adopt(await api.auth.changePassword(currentPassword, newPassword)),
      reload: loadFromStorage,
      can: (permission) => Boolean(session?.permissions.includes(permission)),
    }),
    [status, session, expiresAt, adopt, logout, loadFromStorage, queryClient],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used inside AuthProvider');
  return context;
}

/** The signed-in session; only use below RequireAuth. */
export function useSession(): Session {
  const { session } = useAuth();
  if (!session) throw new Error('useSession needs a signed-in user');
  return session;
}
