import type { LucideIcon } from 'lucide-react';
import {
  Ban,
  CircleCheck,
  CircleDashed,
  CircleX,
  Clock,
  Hourglass,
  LoaderCircle,
  MousePointerClick,
  RotateCcw,
  TriangleAlert,
  CircleSlash,
  Radio,
} from 'lucide-react';

export type Tone = 'neutral' | 'good' | 'warn' | 'bad' | 'info' | 'accent';

export interface StatusMeta {
  label: string;
  tone: Tone;
  icon: LucideIcon;
  /** The status is still moving: the badge shows a live pulse. */
  live?: boolean;
}

const STATUS: Record<string, StatusMeta> = {
  // payments & attempts
  CREATED: { label: 'Created', tone: 'neutral', icon: CircleDashed },
  INITIATING: { label: 'Initiating', tone: 'info', icon: LoaderCircle, live: true },
  REQUIRES_ACTION: { label: 'Awaiting customer', tone: 'warn', icon: MousePointerClick, live: true },
  PROCESSING: { label: 'Processing', tone: 'info', icon: LoaderCircle, live: true },
  SUCCEEDED: { label: 'Succeeded', tone: 'good', icon: CircleCheck },
  FAILED: { label: 'Failed', tone: 'bad', icon: CircleX },
  CANCELLED: { label: 'Cancelled', tone: 'neutral', icon: Ban },
  EXPIRED: { label: 'Expired', tone: 'neutral', icon: Hourglass },
  ERROR: { label: 'Gateway error', tone: 'bad', icon: TriangleAlert },
  // refunds & deliveries
  PENDING: { label: 'Pending', tone: 'info', icon: Clock, live: true },
  // reconciliation
  OPEN: { label: 'Open', tone: 'warn', icon: TriangleAlert },
  RESOLVED: { label: 'Resolved', tone: 'good', icon: CircleCheck },
  // API keys & members
  ACTIVE: { label: 'Active', tone: 'good', icon: CircleCheck },
  REVOKED: { label: 'Revoked', tone: 'neutral', icon: CircleSlash },
  INVITED: { label: 'Invited', tone: 'info', icon: Clock },
  DISABLED: { label: 'Disabled', tone: 'neutral', icon: CircleSlash },
  // gateway events
  RECEIVED: { label: 'Received', tone: 'info', icon: Radio, live: true },
  PROCESSED: { label: 'Processed', tone: 'good', icon: CircleCheck },
  IGNORED: { label: 'Ignored', tone: 'neutral', icon: CircleSlash },
  // misc
  REFUNDED: { label: 'Refunded', tone: 'neutral', icon: RotateCcw },
};

export function statusMeta(status: string | null | undefined): StatusMeta {
  if (!status) return { label: 'Unknown', tone: 'neutral', icon: CircleDashed };
  return STATUS[status.toUpperCase()] ?? { label: status.charAt(0) + status.slice(1).toLowerCase().replace(/_/g, ' '), tone: 'neutral', icon: CircleDashed };
}

export interface ConnectorBrand {
  name: string;
  /** Monogram tile colours; never used for data marks. */
  bg: string;
  fg: string;
  glyph: string;
}

const CONNECTORS: Record<string, ConnectorBrand> = {
  stripe: { name: 'Stripe', bg: '#635bff', fg: '#ffffff', glyph: 'S' },
  razorpay: { name: 'Razorpay', bg: '#0b1f4d', fg: '#5fa8ff', glyph: 'R' },
  cashfree: { name: 'Cashfree', bg: '#5b2cc9', fg: '#ffffff', glyph: 'C' },
  payu: { name: 'PayU', bg: '#a3c51a', fg: '#0f1a00', glyph: 'P' },
  adyen: { name: 'Adyen', bg: '#0abf53', fg: '#ffffff', glyph: 'A' },
};

export function connectorBrand(code: string | null | undefined): ConnectorBrand {
  if (!code) return { name: 'Unrouted', bg: '#71717a', fg: '#ffffff', glyph: '?' };
  return CONNECTORS[code.toLowerCase()] ?? { name: code.charAt(0).toUpperCase() + code.slice(1), bg: '#3f3f46', fg: '#ffffff', glyph: code.charAt(0).toUpperCase() };
}

export const PERMISSIONS = {
  paymentsRead: 'payments:read',
  paymentsWrite: 'payments:write',
  refundsRead: 'refunds:read',
  refundsWrite: 'refunds:write',
  connectorsRead: 'connectors:read',
  connectorsManage: 'connectors:manage',
  routingRead: 'routing:read',
  routingManage: 'routing:manage',
  reconciliationRead: 'reconciliation:read',
  reconciliationManage: 'reconciliation:manage',
  developersManage: 'developers:manage',
  eventsRead: 'events:read',
  auditRead: 'audit:read',
  analyticsRead: 'analytics:read',
  teamManage: 'team:manage',
  merchantManage: 'merchant:manage',
} as const;

export const API_KEY_SCOPES: { scope: string; label: string; description: string }[] = [
  { scope: 'payments:read', label: 'Read payments', description: 'List and fetch payments and their timelines' },
  { scope: 'payments:write', label: 'Create payments', description: 'Create, cancel and sync payments' },
  { scope: 'refunds:read', label: 'Read refunds', description: 'List and fetch refunds' },
  { scope: 'refunds:write', label: 'Create refunds', description: 'Refund payments in full or in part' },
  { scope: 'events:read', label: 'Read events', description: 'Events and webhook delivery logs' },
  { scope: 'analytics:read', label: 'Read analytics', description: 'Volume, success rates and gateway performance' },
  { scope: 'reconciliation:read', label: 'Read reconciliation', description: 'Reconciliation cases' },
  { scope: 'connectors:read', label: 'Read connectors', description: 'Gateway connector status (never credentials)' },
  { scope: 'routing:read', label: 'Read routing', description: 'Routing rules and routing simulation' },
];

export const DEFAULT_API_KEY_SCOPES = ['payments:read', 'payments:write', 'refunds:read', 'refunds:write', 'events:read'];

export const COMMON_CURRENCIES = ['INR', 'USD', 'EUR', 'GBP', 'AUD', 'CAD', 'SGD', 'AED', 'JPY'];

export const PAYMENT_METHODS = ['CARD', 'UPI', 'NETBANKING', 'WALLET', 'EMI', 'PAYLATER'];

export const RESOLUTION_LABELS: Record<string, { label: string; description: string }> = {
  MARK_SUCCEEDED: { label: 'Mark as succeeded', description: 'The money was collected. The payment (or refund) is completed.' },
  MARK_FAILED: { label: 'Mark as failed', description: 'The money was not collected. The payment (or refund) is closed as failed.' },
  DISMISS: { label: 'Dismiss', description: 'Nothing needs to change. The case is closed with your note.' },
  AUTO_RESOLVED: { label: 'Resolved automatically', description: 'The gateway reported a final status.' },
};
