import type { LucideIcon } from 'lucide-react';
import { CreditCard, History, KeyRound, LayoutDashboard, PlugZap, Radio, Route, Scale, ScrollText, Settings, Undo2, Webhook } from 'lucide-react';
import { PERMISSIONS } from '../../lib/meta';

export interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  permission?: string;
  keywords?: string;
}

export interface NavSection {
  title: string | null;
  items: NavItem[];
}

export const NAV: NavSection[] = [
  {
    title: null,
    items: [{ to: '/dashboard', label: 'Overview', icon: LayoutDashboard, permission: PERMISSIONS.analyticsRead, keywords: 'dashboard analytics home' }],
  },
  {
    title: 'Payments',
    items: [
      { to: '/payments', label: 'Payments', icon: CreditCard, permission: PERMISSIONS.paymentsRead, keywords: 'transactions charges orders' },
      { to: '/refunds', label: 'Refunds', icon: Undo2, permission: PERMISSIONS.refundsRead },
      { to: '/reconciliation', label: 'Reconciliation', icon: Scale, permission: PERMISSIONS.reconciliationRead, keywords: 'cases mismatch' },
    ],
  },
  {
    title: 'Orchestration',
    items: [
      { to: '/connectors', label: 'Connectors', icon: PlugZap, permission: PERMISSIONS.connectorsRead, keywords: 'gateways stripe razorpay cashfree payu adyen credentials' },
      { to: '/routing', label: 'Routing', icon: Route, permission: PERMISSIONS.routingRead, keywords: 'rules failover weighted simulate' },
    ],
  },
  {
    title: 'Developers',
    items: [
      { to: '/developers/api-keys', label: 'API keys', icon: KeyRound, permission: PERMISSIONS.developersManage, keywords: 'secret token integration' },
      { to: '/developers/webhooks', label: 'Webhooks', icon: Webhook, permission: PERMISSIONS.eventsRead, keywords: 'endpoints notifications deliveries' },
      { to: '/developers/events', label: 'Events', icon: Radio, permission: PERMISSIONS.eventsRead },
      { to: '/developers/gateway-logs', label: 'Gateway logs', icon: ScrollText, permission: PERMISSIONS.eventsRead, keywords: 'inbound webhooks provider' },
    ],
  },
  {
    title: 'Account',
    items: [
      { to: '/settings', label: 'Settings', icon: Settings, keywords: 'business team password brand' },
      { to: '/settings/audit-log', label: 'Audit log', icon: History, permission: PERMISSIONS.auditRead, keywords: 'activity history' },
    ],
  },
];

export function visibleNav(can: (permission: string) => boolean): NavSection[] {
  return NAV.map((section) => ({ ...section, items: section.items.filter((item) => !item.permission || can(item.permission)) })).filter(
    (section) => section.items.length > 0,
  );
}
