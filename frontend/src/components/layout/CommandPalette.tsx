import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { useQuery } from '@tanstack/react-query';
import { ArrowRight, BookOpen, CornerDownLeft, CreditCard, LogOut, Moon, Plus, Search, Sun } from 'lucide-react';
import { api, apiDocsUrl } from '../../lib/api';
import { formatMoney, isUuid } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { useDebounced } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useTheme } from '../../app/theme';
import { StatusBadge, Kbd } from '../ui/Badge';
import { visibleNav } from './nav';

interface Command {
  id: string;
  group: string;
  label: string;
  hint?: ReactNode;
  icon: ReactNode;
  keywords?: string;
  run: () => void;
}

export function CommandPalette({ open, onClose }: { open: boolean; onClose: () => void }) {
  const navigate = useNavigate();
  const { can, logout } = useAuth();
  const { resolved, setPreference } = useTheme();
  const [query, setQuery] = useState('');
  const [index, setIndex] = useState(0);
  const input = useRef<HTMLInputElement>(null);
  const list = useRef<HTMLDivElement>(null);
  const debounced = useDebounced(query.trim(), 220);

  useEffect(() => {
    if (open) {
      setQuery('');
      setIndex(0);
      window.setTimeout(() => input.current?.focus(), 20);
    }
  }, [open]);

  const canSearchPayments = can(PERMISSIONS.paymentsRead);
  const payments = useQuery({
    queryKey: ['command-search', debounced],
    queryFn: () => api.payments.list({ q: debounced, size: 5 }),
    enabled: open && canSearchPayments && debounced.length >= 3 && !isUuid(debounced),
    staleTime: 10_000,
  });

  const commands = useMemo<Command[]>(() => {
    const go = (to: string) => () => {
      onClose();
      navigate(to);
    };
    const out: Command[] = [];
    const q = query.trim();
    if (isUuid(q) && canSearchPayments) {
      out.push({ id: 'open-payment', group: 'Jump to', label: `Open payment ${q.slice(0, 8)}…`, icon: <CreditCard />, run: go(`/payments/${q}`) });
    }
    for (const payment of payments.data?.items ?? []) {
      out.push({
        id: `payment-${payment.id}`,
        group: 'Payments',
        label: `${formatMoney(payment.amount, payment.currency)} · ${payment.orderId ?? payment.id.slice(0, 8)}`,
        hint: <StatusBadge status={payment.status} />,
        icon: <CreditCard />,
        keywords: `${payment.orderId ?? ''} ${payment.customer?.email ?? ''} ${payment.customer?.name ?? ''}`,
        run: go(`/payments/${payment.id}`),
      });
    }
    if (can(PERMISSIONS.paymentsWrite)) {
      out.push({ id: 'new-payment', group: 'Actions', label: 'Create a payment', icon: <Plus />, keywords: 'new charge link checkout', run: go('/payments?new=1') });
    }
    out.push({
      id: 'theme',
      group: 'Actions',
      label: resolved === 'dark' ? 'Switch to light theme' : 'Switch to dark theme',
      icon: resolved === 'dark' ? <Sun /> : <Moon />,
      keywords: 'appearance mode colour color',
      run: () => {
        onClose();
        setPreference(resolved === 'dark' ? 'light' : 'dark', { x: window.innerWidth / 2, y: 80 });
      },
    });
    out.push({
      id: 'docs',
      group: 'Actions',
      label: 'Open the API reference',
      icon: <BookOpen />,
      keywords: 'docs swagger openapi',
      run: () => {
        onClose();
        window.open(apiDocsUrl, '_blank', 'noopener');
      },
    });
    for (const section of visibleNav(can)) {
      for (const item of section.items) {
        const Icon = item.icon;
        out.push({ id: `nav-${item.to}`, group: 'Go to', label: item.label, icon: <Icon />, keywords: `${section.title ?? ''} ${item.keywords ?? ''}`, run: go(item.to) });
      }
    }
    out.push({
      id: 'logout',
      group: 'Account',
      label: 'Sign out',
      icon: <LogOut />,
      run: () => {
        onClose();
        logout();
      },
    });
    if (!q) return out.filter((c) => c.group !== 'Payments');
    const needle = q.toLowerCase();
    return out.filter((c) => c.group === 'Payments' || c.id === 'open-payment' || `${c.label} ${c.keywords ?? ''} ${c.group}`.toLowerCase().includes(needle));
  }, [query, payments.data, can, canSearchPayments, navigate, onClose, resolved, setPreference, logout]);

  useEffect(() => setIndex(0), [query, payments.data]);

  useEffect(() => {
    list.current?.querySelector<HTMLElement>(`[data-index="${index}"]`)?.scrollIntoView({ block: 'nearest' });
  }, [index]);

  const onKeyDown = (event: React.KeyboardEvent) => {
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      setIndex((i) => Math.min(commands.length - 1, i + 1));
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      setIndex((i) => Math.max(0, i - 1));
    } else if (event.key === 'Enter') {
      event.preventDefault();
      commands[index]?.run();
    } else if (event.key === 'Escape') {
      event.preventDefault();
      onClose();
    }
  };

  let lastGroup = '';

  return createPortal(
    <AnimatePresence>
      {open && (
        <div className="fixed inset-0 z-[70] flex items-start justify-center px-4 pt-[12vh]">
          <motion.div className="absolute inset-0 bg-[rgb(10_10_14/0.4)] backdrop-blur-[3px]" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} onClick={onClose} />
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-label="Command menu"
            initial={{ opacity: 0, scale: 0.96, y: -8 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.97, y: -6 }}
            transition={{ type: 'spring', stiffness: 520, damping: 38 }}
            className="relative w-full max-w-xl overflow-hidden rounded-2xl bg-surface shadow-pop"
            onKeyDown={onKeyDown}
          >
            <div className="flex items-center gap-3 border-b border-line px-4">
              <Search className="h-[18px] w-[18px] shrink-0 text-ink-3" />
              <input
                ref={input}
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Search payments by order ID or email, or jump to a page…"
                className="h-14 w-full bg-transparent text-[15px] text-ink outline-none placeholder:text-ink-3"
                role="combobox"
                aria-expanded="true"
                aria-controls="command-list"
                aria-activedescendant={commands[index] ? `cmd-${commands[index].id}` : undefined}
              />
              {payments.isFetching && <span className="h-4 w-4 shrink-0 animate-spin rounded-full border-2 border-line-strong border-t-accent" />}
            </div>
            <div ref={list} id="command-list" role="listbox" className="max-h-[52vh] overflow-y-auto p-2">
              {commands.length === 0 && <div className="px-3 py-10 text-center text-[13.5px] text-ink-3">No results for “{query}”.</div>}
              {commands.map((command, i) => {
                const header = command.group !== lastGroup ? command.group : null;
                lastGroup = command.group;
                const selected = i === index;
                return (
                  <div key={command.id}>
                    {header && <div className="px-3 pb-1.5 pt-3 text-[11px] font-medium uppercase tracking-[0.08em] text-ink-3 first:pt-1">{header}</div>}
                    <button
                      type="button"
                      id={`cmd-${command.id}`}
                      role="option"
                      aria-selected={selected}
                      data-index={i}
                      onMouseMove={() => setIndex(i)}
                      onClick={command.run}
                      className={clsx('relative flex h-10 w-full items-center gap-3 rounded-lg px-3 text-left text-[14px]', selected ? 'text-ink' : 'text-ink-2')}
                    >
                      {selected && (
                        <motion.span layoutId="command-selection" className="absolute inset-0 rounded-lg bg-surface-3" transition={{ type: 'spring', stiffness: 700, damping: 45 }} />
                      )}
                      <span className="relative text-ink-3 [&>svg]:h-4 [&>svg]:w-4">{command.icon}</span>
                      <span className="relative flex-1 truncate">{command.label}</span>
                      {command.hint && <span className="relative">{command.hint}</span>}
                      {selected && <ArrowRight className="relative h-4 w-4 text-ink-3" />}
                    </button>
                  </div>
                );
              })}
            </div>
            <div className="flex items-center gap-4 border-t border-line bg-surface-2 px-4 py-2.5 text-[12px] text-ink-3">
              <span className="inline-flex items-center gap-1.5">
                <Kbd>↑</Kbd>
                <Kbd>↓</Kbd> to move
              </span>
              <span className="inline-flex items-center gap-1.5">
                <Kbd>
                  <CornerDownLeft className="h-3 w-3" />
                </Kbd>{' '}
                to open
              </span>
              <span className="ml-auto inline-flex items-center gap-1.5">
                <Kbd>Esc</Kbd> to close
              </span>
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>,
    document.body,
  );
}
