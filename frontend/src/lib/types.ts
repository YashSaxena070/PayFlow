// Shapes of the FluxPay REST API (v1). Amounts are always integers in the currency's minor unit.

export type UUID = string;
export type Instant = string;

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

// ---- Identity -------------------------------------------------------------------------------------------------

export interface SessionUser {
  id: UUID;
  email: string;
  fullName: string;
  lastLoginAt: Instant | null;
  emailVerified: boolean;
  /** True when this deployment sends email and requires a confirmed address for sensitive actions. */
  emailVerificationRequired: boolean;
  mfaEnabled: boolean;
}

export interface SessionMerchant {
  id: UUID;
  name: string;
  brandColor: string | null;
}

export interface Membership {
  merchantId: UUID;
  merchantName: string;
  role: string;
}

export interface Session {
  user: SessionUser;
  merchant: SessionMerchant;
  role: string;
  permissions: string[];
  memberships: Membership[];
  environment: string;
}

export interface AuthResponse {
  token: string;
  expiresAt: Instant;
  session: Session;
}

export interface PublicConfig {
  signupEnabled: boolean;
  environment: string;
}

export type Role = 'ADMIN' | 'DEVELOPER' | 'OPERATOR' | 'ANALYST';

export interface RoleInfo {
  id: Role;
  label: string;
  description: string;
  permissions: string[];
}

export interface TeamMember {
  id: UUID;
  userId: UUID;
  email: string;
  fullName: string;
  role: Role;
  status: string;
  lastLoginAt: Instant | null;
  joinedAt: Instant;
  you: boolean;
}

export interface AddMemberResponse {
  member: TeamMember;
  temporaryPassword: string | null;
}

export interface ApiKey {
  id: UUID;
  name: string;
  prefix: string;
  scopes: string[];
  status: 'ACTIVE' | 'REVOKED' | 'EXPIRED';
  createdAt: Instant;
  lastUsedAt: Instant | null;
  expiresAt: Instant | null;
  revokedAt: Instant | null;
}

export interface CreatedApiKey {
  key: ApiKey;
  secret: string;
}

export interface Merchant {
  id: UUID;
  name: string;
  status: string;
  supportEmail: string | null;
  websiteUrl: string | null;
  defaultReturnUrl: string | null;
  countryCode: string | null;
  brandColor: string | null;
  environment: string;
  createdAt: Instant;
  updatedAt: Instant;
}

// ---- Payments -------------------------------------------------------------------------------------------------

export type PaymentStatus = 'CREATED' | 'REQUIRES_ACTION' | 'PROCESSING' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'EXPIRED';
export type AttemptStatus =
  | 'INITIATING'
  | 'REQUIRES_ACTION'
  | 'PROCESSING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCELLED'
  | 'EXPIRED'
  | 'ERROR';

export const OPEN_PAYMENT_STATUSES: PaymentStatus[] = ['CREATED', 'REQUIRES_ACTION', 'PROCESSING'];

export interface Customer {
  id?: string | null;
  name?: string | null;
  email?: string | null;
  phone?: string | null;
}

export type NextActionType = 'REDIRECT' | 'FORM_POST' | 'SDK';

export interface NextAction {
  type: NextActionType;
  url?: string;
  method?: string;
  fields?: Record<string, string>;
  sdk?: string;
  params?: Record<string, unknown>;
}

export interface RoutingExclusion {
  connector: string;
  reason: string;
}

export interface RoutingExplanation {
  strategy: RoutingStrategy;
  ruleId: UUID | null;
  ruleName: string | null;
  conditions: string | null;
  summary: string | null;
  route: { connector: string; note: string | null }[];
  excluded: RoutingExclusion[];
  requestedConnector: string | null;
}

export interface Attempt {
  id: UUID;
  attemptNumber: number;
  connector: string;
  status: AttemptStatus;
  providerReference: string | null;
  providerTransactionId: string | null;
  paymentMethod: string | null;
  mode: string | null;
  credentialSource: string | null;
  rawStatus: string | null;
  failureCode: string | null;
  failureMessage: string | null;
  latencyMs: number | null;
  submittedAt: Instant | null;
  completedAt: Instant | null;
}

export interface Payment {
  id: UUID;
  status: PaymentStatus;
  amount: number;
  amountRefunded: number;
  amountRefundable: number;
  currency: string;
  orderId: string | null;
  description: string | null;
  paymentMethod: string | null;
  customer: Customer | null;
  metadata: Record<string, string> | null;
  connector: string | null;
  mode: string | null;
  attemptCount: number;
  failureCode: string | null;
  failureMessage: string | null;
  checkoutUrl: string | null;
  clientSecret: string | null;
  nextAction: NextAction | null;
  returnUrl: string | null;
  routing: RoutingExplanation | null;
  attempts: Attempt[] | null;
  expiresAt: Instant | null;
  succeededAt: Instant | null;
  createdAt: Instant;
  updatedAt: Instant;
}

export interface CreatePaymentInput {
  amount: number;
  currency: string;
  orderId?: string;
  description?: string;
  paymentMethod?: string;
  customer?: Customer;
  returnUrl?: string;
  metadata?: Record<string, string>;
  connector?: string;
  expiresInMinutes?: number;
}

export interface TimelineEntry {
  at: Instant;
  kind: 'payment' | 'attempt' | 'refund' | 'case' | string;
  title: string;
  detail: string | null;
  status: string | null;
  reference: string | null;
}

// ---- Refunds --------------------------------------------------------------------------------------------------

export type RefundStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED';

export interface Refund {
  id: UUID;
  paymentId: UUID;
  attemptId: UUID;
  status: RefundStatus;
  amount: number;
  currency: string;
  reason: string | null;
  connector: string;
  providerRefundReference: string | null;
  failureCode: string | null;
  failureMessage: string | null;
  createdBy: string | null;
  createdAt: Instant;
  updatedAt: Instant;
  completedAt: Instant | null;
}

// ---- Connectors -----------------------------------------------------------------------------------------------

export interface CredentialField {
  key: string;
  label: string;
  secret: boolean;
  required: boolean;
  placeholder: string | null;
  help: string | null;
  set: boolean;
  value: string | null;
}

export interface Connector {
  id: UUID | null;
  code: string;
  displayName: string;
  integration: string;
  nextActionType: string;
  enabled: boolean;
  priority: number;
  weight: number;
  mode: 'TEST' | 'LIVE';
  credentialSource: string | null;
  configured: boolean;
  usable: boolean;
  unavailableReason: string | null;
  credentialsHint: string | null;
  credentialFields: CredentialField[];
  modeFromCredentials: boolean;
  currencies: string[];
  methods: string[];
  requiredCustomerFields: string[];
  webhookUrl: string | null;
  webhookSigningConfigured: boolean;
  webhookEvents: string[];
  docsUrl: string | null;
  circuit: { state: 'CLOSED' | 'OPEN' | 'HALF_OPEN' | string; failureRate: number | null; recentCalls: number } | null;
  updatedAt: Instant | null;
}

export interface UpdateConnectorInput {
  enabled?: boolean;
  priority?: number;
  weight?: number;
  mode?: 'TEST' | 'LIVE';
  credentials?: Record<string, string>;
  /** Required with credentials (step-up authentication). */
  currentPassword?: string;
  /** Authenticator or recovery code, when two-factor authentication is on. */
  otp?: string;
}

export interface MfaSetup {
  secret: string;
  otpauthUri: string;
}

export interface ConnectorVerification {
  code: string;
  valid: boolean;
  message: string;
  mode: string | null;
  credentialSource: string | null;
  latencyMs: number;
  checkedAt: Instant;
}

// ---- Routing --------------------------------------------------------------------------------------------------

export type RoutingStrategy = 'PRIORITY' | 'WEIGHTED' | 'SUCCESS_RATE';

export interface StrategyInfo {
  code: RoutingStrategy;
  label: string;
  description: string;
}

export interface RoutingConditions {
  currencies?: string[];
  paymentMethods?: string[];
  minAmount?: number | null;
  maxAmount?: number | null;
  metadata?: Record<string, string>;
}

export interface RuleConnector {
  connector: string;
  weight: number | null;
}

export interface RoutingRule {
  id: UUID;
  name: string;
  description: string | null;
  strategy: RoutingStrategy;
  strategyLabel: string;
  priority: number;
  enabled: boolean;
  conditions: RoutingConditions;
  conditionsSummary: string;
  connectors: RuleConnector[];
  version: number | null;
  createdAt: Instant;
  updatedAt: Instant;
}

export interface RoutingRuleInput {
  name: string;
  description?: string;
  strategy: RoutingStrategy;
  priority: number;
  enabled: boolean;
  conditions: RoutingConditions;
  connectors: RuleConnector[];
  version?: number | null;
}

export interface RoutingDecision {
  strategy: RoutingStrategy;
  strategyLabel: string;
  ruleId: UUID | null;
  ruleName: string | null;
  conditions: string | null;
  summary: string;
  route: { connector: string; displayName: string; mode: string; credentialSource: string; note: string | null }[];
  excluded: RoutingExclusion[];
}

export interface SimulateRoutingInput {
  amount: number;
  currency: string;
  paymentMethod?: string;
  customer?: Customer;
  metadata?: Record<string, string>;
  connector?: string;
}

// ---- Reconciliation -------------------------------------------------------------------------------------------

export type CaseResolution = 'MARK_SUCCEEDED' | 'MARK_FAILED' | 'DISMISS' | 'AUTO_RESOLVED';

export interface ReconciliationCase {
  id: UUID;
  type: string;
  typeLabel: string;
  status: 'OPEN' | 'RESOLVED';
  paymentId: UUID;
  attemptId: UUID | null;
  refundId: UUID | null;
  expectedStatus: string | null;
  providerStatus: string | null;
  details: string | null;
  resolution: CaseResolution | null;
  resolutionReason: string | null;
  resolvedBy: string | null;
  createdAt: Instant;
  resolvedAt: Instant | null;
}

export interface ReconciliationSummary {
  open: number;
  openByType: { type: string; label: string; count: number; resolutions: CaseResolution[] }[];
}

export interface ReconciliationRun {
  paymentsChecked: number;
  refundsChecked: number;
  paymentsChanged: number;
  refundsChanged: number;
  openCases: number;
}

// ---- Developers -----------------------------------------------------------------------------------------------

export interface DeliveryStats {
  succeeded: number;
  failed: number;
  pending: number;
  lastAttemptAt: Instant | null;
}

export interface WebhookEndpoint {
  id: UUID;
  url: string;
  description: string | null;
  events: string[];
  enabled: boolean;
  createdAt: Instant;
  updatedAt: Instant;
  last24Hours: DeliveryStats | null;
}

export interface WebhookSecret {
  endpoint: WebhookEndpoint;
  secret: string;
}

export type DeliveryStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED';

export interface Delivery {
  id: UUID;
  endpointId: UUID;
  endpointUrl: string | null;
  eventId: UUID;
  eventType: string;
  status: DeliveryStatus;
  attemptCount: number;
  nextAttemptAt: Instant | null;
  lastAttemptAt: Instant | null;
  lastResponseStatus: number | null;
  lastResponseBody: string | null;
  lastError: string | null;
  lastDurationMs: number | null;
  createdAt: Instant;
  payload?: unknown;
}

export interface EventType {
  type: string;
  description: string;
}

export interface FluxEvent {
  id: UUID;
  type: string;
  description: string | null;
  objectType: string | null;
  objectId: UUID | null;
  createdAt: Instant;
  relayedAt: Instant | null;
  payload?: unknown;
  deliveries?: Delivery[] | null;
}

export interface GatewayEvent {
  id: UUID;
  connector: string;
  providerEventId: string | null;
  eventType: string | null;
  status: string;
  error: string | null;
  paymentId: UUID | null;
  attemptId: UUID | null;
  refundId: UUID | null;
  payload: string | null;
  receivedAt: Instant;
  processedAt: Instant | null;
}

export interface AuditLog {
  id: UUID;
  action: string;
  resourceType: string | null;
  resourceId: string | null;
  actorType: string | null;
  actorId: UUID | null;
  actorLabel: string | null;
  ipAddress: string | null;
  correlationId: string | null;
  metadata: unknown;
  createdAt: Instant;
}

// ---- Analytics ------------------------------------------------------------------------------------------------

export interface AnalyticsTotals {
  payments: number;
  succeeded: number;
  failed: number;
  open: number;
  abandoned: number;
  successRate: number | null;
  grossVolumeMinor: number;
  refundedMinor: number;
  netVolumeMinor: number;
  averageTicketMinor: number | null;
}

export interface AnalyticsOverview {
  window: { from: Instant; to: Instant; timezone: string; granularity: 'hour' | 'day' | string };
  currency: string | null;
  currencies: string[];
  totals: AnalyticsTotals;
  previous: AnalyticsTotals;
  series: { start: Instant; payments: number; succeeded: number; failed: number; volumeMinor: number }[];
  connectors: {
    connector: string;
    name: string;
    attempts: number;
    succeeded: number;
    failed: number;
    successRate: number | null;
    volumeMinor: number;
    averageLatencyMs: number | null;
  }[];
  methods: { method: string; payments: number; succeeded: number; successRate: number | null }[];
  declines: { code: string; message: string | null; count: number }[];
  refunds: { count: number; succeeded: number; pending: number; failed: number; amountMinor: number };
  openCases: number;
}

// ---- Checkout (public) ----------------------------------------------------------------------------------------

export interface CheckoutSession {
  id: UUID;
  status: PaymentStatus;
  amount: number;
  currency: string;
  description: string | null;
  orderId: string | null;
  merchant: { name: string; brandColor: string | null; supportEmail: string | null; websiteUrl: string | null };
  customer: { name: string | null; email: string | null; phone: string | null } | null;
  paymentMethod: string | null;
  availableMethods: string[];
  connector: string | null;
  connectorName: string | null;
  mode: string | null;
  nextAction: NextAction | null;
  attemptStatus: AttemptStatus | null;
  failureMessage: string | null;
  canRetry: boolean;
  canCancel: boolean;
  attemptsUsed: number;
  maxAttempts: number;
  returnUrl: string | null;
  expiresAt: Instant | null;
  succeededAt: Instant | null;
  /** Set when the page should move the customer to this gateway on its own after a gateway-side decline. */
  autoSwitchTo?: string | null;
}

export interface Health {
  status: 'UP' | 'DEGRADED';
  service: string;
  version: string;
  environment: string;
  database: 'UP' | 'DOWN';
  time: Instant;
}
