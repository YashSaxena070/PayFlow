import type {
  AddMemberResponse,
  AnalyticsOverview,
  ApiKey,
  AuditLog,
  AuthResponse,
  CaseResolution,
  CheckoutSession,
  Connector,
  ConnectorVerification,
  MfaSetup,
  CreatedApiKey,
  CreatePaymentInput,
  Delivery,
  DeliveryStatus,
  EventType,
  FluxEvent,
  GatewayEvent,
  Health,
  Merchant,
  Page,
  Payment,
  PublicConfig,
  ReconciliationCase,
  ReconciliationRun,
  ReconciliationSummary,
  Refund,
  Role,
  RoleInfo,
  RoutingDecision,
  RoutingRule,
  RoutingRuleInput,
  Session,
  SimulateRoutingInput,
  StrategyInfo,
  TeamMember,
  TimelineEntry,
  UpdateConnectorInput,
  WebhookEndpoint,
  WebhookSecret,
} from './types';

/**
 * The API is served from the same origin by default (nginx or the Vite dev server proxy /api to the backend).
 * Set VITE_API_URL at build time when the API lives on another origin.
 */
const API_ORIGIN = (import.meta.env.VITE_API_URL ?? '').trim().replace(/\/+$/, '');

export const apiBase = API_ORIGIN || window.location.origin;
export const apiDocsUrl = `${apiBase}/docs`;

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details: string[];
  readonly correlationId?: string;

  constructor(status: number, code: string, message: string, details: string[] = [], correlationId?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
    this.correlationId = correlationId;
  }
}

export function isApiError(error: unknown, code?: string): error is ApiError {
  return error instanceof ApiError && (code === undefined || error.code === code);
}

type QueryValue = string | number | boolean | null | undefined;

interface RequestOptions {
  query?: Record<string, QueryValue>;
  body?: unknown;
  headers?: Record<string, string>;
  idempotencyKey?: string;
  /** Send the signed-in user's token. Defaults to true. */
  auth?: boolean;
  signal?: AbortSignal;
}

let authToken: string | null = null;
let unauthorizedHandler: (() => void) | null = null;

export function setAuthToken(token: string | null) {
  authToken = token;
}

export function onUnauthorized(handler: (() => void) | null) {
  unauthorizedHandler = handler;
}

const FALLBACK_MESSAGES: Record<number, string> = {
  400: 'The request was not valid.',
  401: 'Your session has ended. Sign in again.',
  403: 'You do not have permission to do that.',
  404: 'Not found.',
  409: 'That conflicts with the current state. Refresh and try again.',
  429: 'Too many requests. Wait a moment and try again.',
  500: 'Something went wrong on our side.',
  502: 'The service is temporarily unavailable.',
  503: 'The service is temporarily unavailable.',
};

async function request<T>(method: string, path: string, options: RequestOptions = {}): Promise<T> {
  const url = new URL(API_ORIGIN + path, window.location.origin);
  for (const [key, value] of Object.entries(options.query ?? {})) {
    if (value !== undefined && value !== null && value !== '') {
      url.searchParams.set(key, String(value));
    }
  }

  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers };
  if (options.body !== undefined) headers['Content-Type'] = 'application/json';
  if (options.auth !== false && authToken) headers.Authorization = `Bearer ${authToken}`;
  if (options.idempotencyKey) headers['Idempotency-Key'] = options.idempotencyKey;

  let response: Response;
  try {
    response = await fetch(url, {
      method,
      headers,
      body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
      signal: options.signal,
      credentials: 'omit',
    });
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error;
    throw new ApiError(0, 'NETWORK_ERROR', 'Could not reach FluxPay. Check your connection and try again.');
  }

  const correlationId = response.headers.get('X-Correlation-ID') ?? undefined;
  if (response.status === 204) return undefined as T;

  const text = await response.text();
  let json: unknown = null;
  if (text) {
    try {
      json = JSON.parse(text);
    } catch {
      json = null;
    }
  }

  if (!response.ok) {
    const envelope = json as { error?: { code?: string; message?: string; details?: string[] }; meta?: { correlationId?: string } } | null;
    const error = new ApiError(
      response.status,
      envelope?.error?.code ?? `HTTP_${response.status}`,
      envelope?.error?.message ?? FALLBACK_MESSAGES[response.status] ?? `Request failed (${response.status}).`,
      envelope?.error?.details ?? [],
      envelope?.meta?.correlationId ?? correlationId,
    );
    if (response.status === 401 && options.auth !== false && authToken) unauthorizedHandler?.();
    throw error;
  }

  if (json && typeof json === 'object' && 'data' in json) return (json as { data: T }).data;
  return json as T;
}

const get = <T>(path: string, query?: RequestOptions['query'], signal?: AbortSignal) => request<T>('GET', path, { query, signal });
const post = <T>(path: string, body?: unknown, options: Omit<RequestOptions, 'body'> = {}) =>
  request<T>('POST', path, { ...options, body });
const put = <T>(path: string, body: unknown) => request<T>('PUT', path, { body });
const patch = <T>(path: string, body: unknown) => request<T>('PATCH', path, { body });
const del = <T>(path: string, body?: unknown) => request<T>('DELETE', path, { body });

export interface PageQuery {
  page?: number;
  size?: number;
}

export interface PaymentFilters extends PageQuery {
  status?: string;
  connector?: string;
  currency?: string;
  paymentMethod?: string;
  q?: string;
  from?: string;
  to?: string;
}

const seg = encodeURIComponent;

export const api = {
  health: () => request<Health>('GET', '/api/v1/health', { auth: false }),

  auth: {
    config: () => request<PublicConfig>('GET', '/api/v1/public/config', { auth: false }),
    login: (email: string, password: string, otp?: string, merchantId?: string) =>
      request<AuthResponse>('POST', '/api/v1/auth/login', { body: { email, password, otp, merchantId }, auth: false }),
    register: (input: { businessName: string; fullName: string; email: string; password: string; countryCode?: string }) =>
      request<AuthResponse>('POST', '/api/v1/auth/register', { body: input, auth: false }),
    me: () => get<Session>('/api/v1/auth/me'),
    switchMerchant: (merchantId: string) => post<AuthResponse>('/api/v1/auth/switch-merchant', { merchantId }),
    changePassword: (currentPassword: string, newPassword: string) =>
      post<AuthResponse>('/api/v1/auth/change-password', { currentPassword, newPassword }),
    verifyEmail: (token: string) =>
      request<{ emailVerified: boolean }>('POST', '/api/v1/auth/verify-email', { body: { token }, auth: false }),
    resendVerification: () => post<{ sent: boolean }>('/api/v1/auth/verify-email/resend'),
    mfaSetup: (password: string) => post<MfaSetup>('/api/v1/auth/mfa/setup', { password }),
    mfaEnable: (code: string) => post<{ recoveryCodes: string[] }>('/api/v1/auth/mfa/enable', { code }),
    mfaDisable: (password: string, code: string) => post<{ mfaEnabled: boolean }>('/api/v1/auth/mfa/disable', { password, code }),
  },

  analytics: {
    overview: (query: { range?: string; from?: string; to?: string; timezone?: string; currency?: string }) =>
      get<AnalyticsOverview>('/api/v1/analytics/overview', query),
  },

  payments: {
    list: (filters: PaymentFilters) => get<Page<Payment>>('/api/v1/payments', { ...filters }),
    get: (id: string) => get<Payment>(`/api/v1/payments/${seg(id)}`),
    timeline: (id: string) => get<TimelineEntry[]>(`/api/v1/payments/${seg(id)}/timeline`),
    create: (input: CreatePaymentInput, idempotencyKey: string) =>
      post<Payment>('/api/v1/payments', input, { idempotencyKey }),
    cancel: (id: string, reason?: string) => post<Payment>(`/api/v1/payments/${seg(id)}/cancel`, { reason }),
    sync: (id: string) => post<Payment>(`/api/v1/payments/${seg(id)}/sync`),
  },

  refunds: {
    list: (query: PageQuery & { status?: string; paymentId?: string }) => get<Page<Refund>>('/api/v1/refunds', { ...query }),
    forPayment: (paymentId: string) => get<Refund[]>(`/api/v1/payments/${seg(paymentId)}/refunds`),
    get: (id: string) => get<Refund>(`/api/v1/refunds/${seg(id)}`),
    create: (paymentId: string, input: { amount?: number; reason?: string }, idempotencyKey: string) =>
      post<Refund>(`/api/v1/payments/${seg(paymentId)}/refunds`, input, { idempotencyKey }),
    sync: (id: string) => post<Refund>(`/api/v1/refunds/${seg(id)}/sync`),
  },

  connectors: {
    list: () => get<Connector[]>('/api/v1/connectors'),
    get: (code: string) => get<Connector>(`/api/v1/connectors/${seg(code)}`),
    update: (code: string, input: UpdateConnectorInput) => put<Connector>(`/api/v1/connectors/${seg(code)}`, input),
    removeCredentials: (code: string, confirm: { currentPassword: string; otp?: string }) =>
      del<Connector>(`/api/v1/connectors/${seg(code)}/credentials`, confirm),
    verify: (code: string) => post<ConnectorVerification>(`/api/v1/connectors/${seg(code)}/verify`),
  },

  routing: {
    strategies: () => get<StrategyInfo[]>('/api/v1/routing/strategies'),
    rules: () => get<RoutingRule[]>('/api/v1/routing/rules'),
    createRule: (input: RoutingRuleInput) => post<RoutingRule>('/api/v1/routing/rules', input),
    updateRule: (id: string, input: RoutingRuleInput) => put<RoutingRule>(`/api/v1/routing/rules/${seg(id)}`, input),
    deleteRule: (id: string) => del<void>(`/api/v1/routing/rules/${seg(id)}`),
    simulate: (input: SimulateRoutingInput) => post<RoutingDecision>('/api/v1/routing/simulate', input),
  },

  reconciliation: {
    summary: () => get<ReconciliationSummary>('/api/v1/reconciliation/summary'),
    cases: (query: PageQuery & { status?: string; type?: string; paymentId?: string }) =>
      get<Page<ReconciliationCase>>('/api/v1/reconciliation/cases', { ...query }),
    get: (id: string) => get<ReconciliationCase>(`/api/v1/reconciliation/cases/${seg(id)}`),
    resolve: (id: string, resolution: CaseResolution, reason?: string) =>
      post<ReconciliationCase>(`/api/v1/reconciliation/cases/${seg(id)}/resolve`, { resolution, reason }),
    run: () => post<ReconciliationRun>('/api/v1/reconciliation/run'),
  },

  apiKeys: {
    list: () => get<ApiKey[]>('/api/v1/api-keys'),
    create: (input: { name: string; scopes: string[]; expiresInDays?: number }) =>
      post<CreatedApiKey>('/api/v1/api-keys', input),
    revoke: (id: string) => del<ApiKey>(`/api/v1/api-keys/${seg(id)}`),
  },

  webhooks: {
    list: () => get<WebhookEndpoint[]>('/api/v1/webhook-endpoints'),
    get: (id: string) => get<WebhookEndpoint>(`/api/v1/webhook-endpoints/${seg(id)}`),
    create: (input: { url: string; description?: string; events: string[]; enabled?: boolean }) =>
      post<WebhookSecret>('/api/v1/webhook-endpoints', input),
    update: (id: string, input: { url?: string; description?: string; events?: string[]; enabled?: boolean }) =>
      patch<WebhookEndpoint>(`/api/v1/webhook-endpoints/${seg(id)}`, input),
    remove: (id: string) => del<void>(`/api/v1/webhook-endpoints/${seg(id)}`),
    rotateSecret: (id: string) => post<WebhookSecret>(`/api/v1/webhook-endpoints/${seg(id)}/rotate-secret`),
    revealSecret: (id: string) => post<WebhookSecret>(`/api/v1/webhook-endpoints/${seg(id)}/reveal-secret`),
    test: (id: string) => post<Delivery>(`/api/v1/webhook-endpoints/${seg(id)}/test`),
  },

  deliveries: {
    list: (query: PageQuery & { endpointId?: string; status?: DeliveryStatus | ''; eventId?: string }) =>
      get<Page<Delivery>>('/api/v1/webhook-deliveries', { ...query }),
    get: (id: string) => get<Delivery>(`/api/v1/webhook-deliveries/${seg(id)}`),
    retry: (id: string) => post<Delivery>(`/api/v1/webhook-deliveries/${seg(id)}/retry`),
  },

  events: {
    types: () => get<EventType[]>('/api/v1/events/types'),
    list: (query: PageQuery & { type?: string; objectId?: string }) => get<Page<FluxEvent>>('/api/v1/events', { ...query }),
    get: (id: string) => get<FluxEvent>(`/api/v1/events/${seg(id)}`),
  },

  gatewayEvents: {
    list: (query: PageQuery & { connector?: string; status?: string; paymentId?: string }) =>
      get<Page<GatewayEvent>>('/api/v1/gateway-events', { ...query }),
    get: (id: string) => get<GatewayEvent>(`/api/v1/gateway-events/${seg(id)}`),
    replay: (id: string) => post<GatewayEvent>(`/api/v1/gateway-events/${seg(id)}/replay`),
  },

  audit: {
    list: (query: PageQuery & { action?: string; resourceType?: string; resourceId?: string }) =>
      get<Page<AuditLog>>('/api/v1/audit-logs', { ...query }),
  },

  team: {
    list: () => get<TeamMember[]>('/api/v1/team'),
    roles: () => get<RoleInfo[]>('/api/v1/team/roles'),
    add: (input: { email: string; fullName?: string; role: Role }) => post<AddMemberResponse>('/api/v1/team', input),
    update: (memberId: string, role: Role) => patch<TeamMember>(`/api/v1/team/${seg(memberId)}`, { role }),
    remove: (memberId: string) => del<void>(`/api/v1/team/${seg(memberId)}`),
  },

  merchant: {
    get: () => get<Merchant>('/api/v1/merchant'),
    update: (input: Partial<Pick<Merchant, 'name' | 'supportEmail' | 'websiteUrl' | 'defaultReturnUrl' | 'countryCode' | 'brandColor'>>) =>
      patch<Merchant>('/api/v1/merchant', input),
  },

  checkout: {
    session: (paymentId: string, credentials: CheckoutCredentials) =>
      request<CheckoutSession>('GET', `/api/v1/checkout/sessions/${seg(paymentId)}`, { auth: false, headers: checkoutHeaders(credentials) }),
    refresh: (paymentId: string, credentials: CheckoutCredentials) =>
      request<CheckoutSession>('POST', `/api/v1/checkout/sessions/${seg(paymentId)}/refresh`, { auth: false, headers: checkoutHeaders(credentials) }),
    retry: (paymentId: string, credentials: CheckoutCredentials, paymentMethod?: string) =>
      request<CheckoutSession>('POST', `/api/v1/checkout/sessions/${seg(paymentId)}/retry`, {
        auth: false,
        headers: checkoutHeaders(credentials),
        body: { paymentMethod },
      }),
    cancel: (paymentId: string, credentials: CheckoutCredentials) =>
      request<CheckoutSession>('POST', `/api/v1/checkout/sessions/${seg(paymentId)}/cancel`, { auth: false, headers: checkoutHeaders(credentials) }),
  },
};

export interface CheckoutCredentials {
  clientSecret?: string | null;
  returnToken?: string | null;
}

function checkoutHeaders({ clientSecret, returnToken }: CheckoutCredentials): Record<string, string> {
  const headers: Record<string, string> = {};
  if (clientSecret) headers['X-Client-Secret'] = clientSecret;
  if (returnToken) headers['X-Return-Token'] = returnToken;
  return headers;
}

/** A random key for the Idempotency-Key header (crypto.randomUUID needs a secure context, so fall back to getRandomValues). */
export function newIdempotencyKey(): string {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/**
 * Keeps one idempotency key per logical submission: retrying the same body after a network failure or a server
 * error reuses the key (so the API can return the original result), anything else gets a fresh key.
 */
export function createIdempotencyTracker() {
  let last: { key: string; body: string; retryable: boolean } | null = null;
  return {
    keyFor(body: unknown): string {
      const serialized = JSON.stringify(body);
      if (last && last.retryable && last.body === serialized) return last.key;
      last = { key: newIdempotencyKey(), body: serialized, retryable: false };
      return last.key;
    },
    failed(error: unknown) {
      if (last) last.retryable = error instanceof ApiError && (error.status === 0 || error.status >= 500);
    },
    reset() {
      last = null;
    },
  };
}
