import { Link, useLocation } from 'react-router-dom';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { useQuery } from '@tanstack/react-query';
import { Check, ChevronsUpDown } from 'lucide-react';
import { api } from '../../lib/api';
import { initials } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { useAuth, useSession } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Logo } from '../ui/Brand';
import { Popover, MenuItem, MenuLabel } from '../ui/Menu';
import { LiveDot } from '../ui/Badge';
import { visibleNav, type NavItem } from './nav';

function bestMatch(pathname: string, items: NavItem[]): string | null {
  let best: string | null = null;
  for (const item of items) {
    if ((pathname === item.to || pathname.startsWith(item.to + '/')) && (!best || item.to.length > best.length)) best = item.to;
  }
  return best;
}

export function Sidebar({ onNavigate, layoutId = 'sidebar-active' }: { onNavigate?: () => void; layoutId?: string }) {
  const { can } = useAuth();
  const { pathname } = useLocation();
  const sections = visibleNav(can);
  const active = bestMatch(pathname, sections.flatMap((s) => s.items));

  const summary = useQuery({
    queryKey: ['reconciliation', 'summary'],
    queryFn: api.reconciliation.summary,
    enabled: can(PERMISSIONS.reconciliationRead),
    refetchInterval: 60_000,
  });
  const openCases = summary.data?.open ?? 0;

  return (
    <div className="flex h-full flex-col">
      <div className="px-4 pb-3 pt-4">
        <Link to="/dashboard" onClick={onNavigate} className="inline-flex rounded-lg px-1 py-1" aria-label="FluxPay home">
          <Logo />
        </Link>
      </div>
      <div className="px-3 pb-3">
        <MerchantSwitcher />
      </div>

      <nav className="flex-1 space-y-5 overflow-y-auto px-3 pb-4" aria-label="Main">
        {sections.map((section) => (
          <div key={section.title ?? 'main'}>
            {section.title && <div className="mb-1 px-2.5 text-[11px] font-medium uppercase tracking-[0.08em] text-ink-3">{section.title}</div>}
            <ul className="space-y-0.5">
              {section.items.map((item) => {
                const isActive = item.to === active;
                const Icon = item.icon;
                return (
                  <li key={item.to}>
                    <Link
                      to={item.to}
                      onClick={onNavigate}
                      aria-current={isActive ? 'page' : undefined}
                      className={clsx(
                        'group relative flex h-8 items-center gap-2.5 rounded-lg px-2.5 text-[13.5px] font-medium transition-colors',
                        isActive ? 'text-ink' : 'text-ink-2 hover:bg-surface-3/70 hover:text-ink',
                      )}
                    >
                      {isActive && (
                        <motion.span
                          layoutId={layoutId}
                          className="absolute inset-0 rounded-lg bg-surface shadow-[0_1px_2px_rgb(0_0_0/0.06),0_0_0_1px_rgb(var(--line))]"
                          transition={{ type: 'spring', stiffness: 520, damping: 40 }}
                        />
                      )}
                      <Icon className={clsx('relative h-4 w-4 shrink-0 transition-colors', isActive ? 'text-accent-text' : 'text-ink-3 group-hover:text-ink-2')} />
                      <span className="relative flex-1 truncate">{item.label}</span>
                      {item.to === '/reconciliation' && openCases > 0 && (
                        <span className="relative rounded-full bg-warn/20 px-1.5 text-[11px] font-semibold text-warn-text tabular">{openCases}</span>
                      )}
                    </Link>
                  </li>
                );
              })}
            </ul>
          </div>
        ))}
      </nav>

      <SystemStatus />
    </div>
  );
}

function MerchantSwitcher() {
  const session = useSession();
  const { switchMerchant } = useAuth();
  const toast = useToast();
  const others = session.memberships.length > 1;

  const trigger = (open: boolean, toggle: () => void) => (
    <button
      type="button"
      onClick={others ? toggle : undefined}
      className={clsx(
        'flex w-full items-center gap-2.5 rounded-xl bg-surface p-2 text-left shadow-card transition-colors',
        others && 'hover:bg-surface-2',
        open && 'bg-surface-2',
        !others && 'cursor-default',
      )}
      aria-haspopup={others ? 'menu' : undefined}
    >
      <span
        className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg text-[12px] font-semibold text-white"
        style={{ backgroundColor: session.merchant.brandColor || 'rgb(var(--accent))' }}
      >
        {initials(session.merchant.name)}
      </span>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-[13px] font-semibold text-ink">{session.merchant.name}</span>
        <span className="block truncate text-[11.5px] text-ink-3">{session.role.charAt(0) + session.role.slice(1).toLowerCase()}</span>
      </span>
      {others && <ChevronsUpDown className="h-4 w-4 shrink-0 text-ink-3" />}
    </button>
  );

  if (!others) return trigger(false, () => undefined);

  return (
    <Popover align="start" panelClassName="w-[248px]" trigger={({ open, toggle }) => trigger(open, toggle)}>
      {(close) => (
        <>
          <MenuLabel>Switch business</MenuLabel>
          {session.memberships.map((membership) => (
            <MenuItem
              key={membership.merchantId}
              description={membership.role.charAt(0) + membership.role.slice(1).toLowerCase()}
              trailing={membership.merchantId === session.merchant.id ? <Check className="h-4 w-4 text-accent-text" /> : undefined}
              onClick={async () => {
                close();
                if (membership.merchantId === session.merchant.id) return;
                try {
                  await switchMerchant(membership.merchantId);
                  toast.success(`Switched to ${membership.merchantName}`);
                } catch (error) {
                  toast.error(error);
                }
              }}
            >
              {membership.merchantName}
            </MenuItem>
          ))}
        </>
      )}
    </Popover>
  );
}

function SystemStatus() {
  const health = useQuery({ queryKey: ['health'], queryFn: api.health, refetchInterval: 60_000, retry: false });
  const up = health.data?.status === 'UP';
  const label = health.isLoading ? 'Checking status…' : up ? 'All systems normal' : 'API degraded';
  return (
    <div className="border-t border-line px-4 py-3">
      <div className="flex items-center gap-2 text-[12px] text-ink-3" title={health.data ? `Version ${health.data.version} · database ${health.data.database.toLowerCase()}` : undefined}>
        <LiveDot tone={health.isLoading ? 'neutral' : up ? 'good' : 'bad'} />
        <span className="truncate">{label}</span>
        {health.data && <span className="ml-auto font-mono text-[11px] opacity-70">v{health.data.version}</span>}
      </div>
    </div>
  );
}
