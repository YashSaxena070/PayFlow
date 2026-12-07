import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { CreditCard, Plus, Search, X } from 'lucide-react';
import { api } from '../../lib/api';
import type { Payment } from '../../lib/types';
import { formatDateTime, formatMoney, formatRelative, methodLabel } from '../../lib/format';
import { PAYMENT_METHODS, PERMISSIONS, connectorBrand } from '../../lib/meta';
import { useDebounced, useQueryState } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { Card, PageHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Input, Select } from '../../components/ui/Form';
import { DataTable, Pagination, type Column } from '../../components/ui/Data';
import { EmptyState, ErrorState, SkeletonRows } from '../../components/ui/Feedback';
import { StatusBadge } from '../../components/ui/Badge';
import { ConnectorName } from '../../components/ui/Brand';
import { CreatePaymentDrawer } from './CreatePaymentDrawer';

const STATUS_FILTERS = [
  { value: '', label: 'All' },
  { value: 'SUCCEEDED', label: 'Succeeded' },
  { value: 'REQUIRES_ACTION', label: 'Awaiting customer' },
  { value: 'PROCESSING', label: 'Processing' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'CANCELLED', label: 'Cancelled' },
  { value: 'EXPIRED', label: 'Expired' },
];

const PERIODS: { value: string; label: string; days?: number }[] = [
  { value: '', label: 'Any time' },
  { value: '1d', label: 'Last 24 hours', days: 1 },
  { value: '7d', label: 'Last 7 days', days: 7 },
  { value: '30d', label: 'Last 30 days', days: 30 },
  { value: '90d', label: 'Last 90 days', days: 90 },
];

const PAGE_SIZE = 25;

export default function PaymentsPage() {
  const { can } = useAuth();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { values, page, set } = useQueryState(['status', 'connector', 'currency', 'method', 'q', 'period'] as const);
  const [search, setSearch] = useState(values.q);
  const debouncedSearch = useDebounced(search.trim(), 350);
  const creating = searchParams.get('new') === '1';

  useEffect(() => {
    if (debouncedSearch !== values.q) set({ q: debouncedSearch });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedSearch]);

  const from = useMemo(() => {
    const days = PERIODS.find((p) => p.value === values.period)?.days;
    return days ? new Date(Date.now() - days * 86_400_000).toISOString() : undefined;
    // Recomputed when the period changes; the window is anchored at that moment.
  }, [values.period]);

  const connectors = useQuery({ queryKey: ['connectors'], queryFn: api.connectors.list, enabled: can(PERMISSIONS.connectorsRead), staleTime: 60_000 });

  const payments = useQuery({
    queryKey: ['payments', 'list', values.status, values.connector, values.currency, values.method, values.q, from, page],
    queryFn: () =>
      api.payments.list({
        status: values.status || undefined,
        connector: values.connector || undefined,
        currency: values.currency || undefined,
        paymentMethod: values.method || undefined,
        q: values.q || undefined,
        from,
        page,
        size: PAGE_SIZE,
      }),
    placeholderData: keepPreviousData,
    refetchInterval: 20_000,
  });

  const filtersActive = Boolean(values.status || values.connector || values.currency || values.method || values.q || values.period);

  const columns: Column<Payment>[] = [
    {
      key: 'amount',
      header: 'Amount',
      cell: (p) => (
        <div className="flex items-baseline gap-1.5">
          <span className="font-semibold text-ink tabular">{formatMoney(p.amount, p.currency)}</span>
          <span className="text-[11.5px] text-ink-3">{p.currency}</span>
        </div>
      ),
    },
    { key: 'status', header: 'Status', cell: (p) => <StatusBadge status={p.status} /> },
    {
      key: 'payment',
      header: 'Payment',
      cell: (p) => (
        <div className="min-w-0 max-w-[260px]">
          <div className="truncate text-ink">{p.description || p.orderId || 'Payment'}</div>
          <div className="mt-0.5 truncate font-mono text-[11.5px] text-ink-3">{p.orderId ?? p.id}</div>
        </div>
      ),
    },
    {
      key: 'customer',
      header: 'Customer',
      hideBelow: 'md',
      cell: (p) =>
        p.customer?.email || p.customer?.name ? (
          <div className="min-w-0 max-w-[220px]">
            <div className="truncate text-ink-2">{p.customer?.name || p.customer?.email}</div>
            {p.customer?.name && p.customer?.email && <div className="truncate text-[12px] text-ink-3">{p.customer.email}</div>}
          </div>
        ) : (
          <span className="text-ink-3">—</span>
        ),
    },
    { key: 'method', header: 'Method', hideBelow: 'lg', cell: (p) => <span className="text-ink-2">{methodLabel(p.paymentMethod)}</span> },
    { key: 'connector', header: 'Gateway', hideBelow: 'lg', cell: (p) => <ConnectorName code={p.connector} /> },
    {
      key: 'created',
      header: 'Created',
      align: 'right',
      cell: (p) => (
        <span className="whitespace-nowrap text-ink-3" title={formatDateTime(p.createdAt, true)}>
          {formatRelative(p.createdAt)}
        </span>
      ),
    },
  ];

  return (
    <>
      <PageHeader
        title="Payments"
        description="Every payment across all your gateways, newest first."
        actions={
          can(PERMISSIONS.paymentsWrite) && (
            <Button
              variant="primary"
              icon={<Plus className="h-4 w-4" />}
              onClick={() =>
                setSearchParams((p) => {
                  const next = new URLSearchParams(p);
                  next.set('new', '1');
                  return next;
                })
              }
            >
              Create payment
            </Button>
          )
        }
      />

      <div className="mb-4 flex gap-1 overflow-x-auto pb-1" role="tablist" aria-label="Filter by status">
        {STATUS_FILTERS.map((s) => {
          const active = values.status === s.value;
          return (
            <button
              key={s.value || 'all'}
              role="tab"
              aria-selected={active}
              onClick={() => set({ status: s.value })}
              className={clsx('relative h-8 shrink-0 rounded-full px-3.5 text-[13px] font-medium transition-colors', active ? 'text-ink' : 'text-ink-3 hover:text-ink-2')}
            >
              {active && <motion.span layoutId="payment-status-filter" className="absolute inset-0 rounded-full bg-surface shadow-card" transition={{ type: 'spring', stiffness: 500, damping: 40 }} />}
              <span className="relative">{s.label}</span>
            </button>
          );
        })}
      </div>

      <Card>
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <div className="min-w-[220px] flex-1">
            <Input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              leading={<Search />}
              placeholder="Search by order ID, payment ID, email or name"
              aria-label="Search payments"
              trailing={
                search ? (
                  <button onClick={() => setSearch('')} className="inline-flex h-6 w-6 items-center justify-center rounded-md hover:bg-surface-3" aria-label="Clear search">
                    <X className="h-3.5 w-3.5" />
                  </button>
                ) : undefined
              }
            />
          </div>
          <Select value={values.period} onChange={(e) => set({ period: e.target.value })} className="w-[150px]" aria-label="Created">
            {PERIODS.map((p) => (
              <option key={p.value} value={p.value}>
                {p.label}
              </option>
            ))}
          </Select>
          <Select value={values.connector} onChange={(e) => set({ connector: e.target.value })} className="w-[150px]" aria-label="Gateway">
            <option value="">All gateways</option>
            {(connectors.data ?? []).map((c) => (
              <option key={c.code} value={c.code}>
                {connectorBrand(c.code).name}
              </option>
            ))}
          </Select>
          <Select value={values.method} onChange={(e) => set({ method: e.target.value })} className="w-[150px]" aria-label="Method">
            <option value="">All methods</option>
            {PAYMENT_METHODS.map((m) => (
              <option key={m} value={m}>
                {methodLabel(m)}
              </option>
            ))}
          </Select>
          <Input value={values.currency} onChange={(e) => set({ currency: e.target.value.toUpperCase().slice(0, 3) })} placeholder="Currency" className="w-[100px] uppercase" aria-label="Currency" maxLength={3} />
          {filtersActive && (
            <Button
              variant="ghost"
              size="sm"
              onClick={() => {
                setSearch('');
                set({ status: null, connector: null, currency: null, method: null, q: null, period: null });
              }}
            >
              Clear filters
            </Button>
          )}
        </div>

        {payments.isError && !payments.data ? (
          <ErrorState error={payments.error} onRetry={() => void payments.refetch()} />
        ) : !payments.data ? (
          <SkeletonRows columns={6} />
        ) : payments.data.items.length === 0 ? (
          filtersActive ? (
            <EmptyState icon={<Search />} title="No payments match these filters" description="Try a different status, period or search." />
          ) : (
            <EmptyState
              icon={<CreditCard />}
              title="No payments yet"
              description="Create one here or call POST /api/v1/payments with an API key."
              action={
                can(PERMISSIONS.paymentsWrite) ? (
                  <Button variant="primary" icon={<Plus className="h-4 w-4" />} onClick={() => setSearchParams({ new: '1' })}>
                    Create payment
                  </Button>
                ) : undefined
              }
            />
          )
        ) : (
          <>
            <DataTable columns={columns} rows={payments.data.items} rowKey={(p) => p.id} onRowClick={(p) => navigate(`/payments/${p.id}`)} dimmed={payments.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={payments.data.totalItems} totalPages={payments.data.totalPages} onPage={(p) => set({ page: p })} />
          </>
        )}
      </Card>

      <CreatePaymentDrawer
        open={creating}
        onClose={() =>
          setSearchParams(
            (p) => {
              const next = new URLSearchParams(p);
              next.delete('new');
              return next;
            },
            { replace: true },
          )
        }
      />
    </>
  );
}

