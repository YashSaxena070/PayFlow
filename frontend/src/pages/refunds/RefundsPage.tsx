import { useNavigate } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { RefreshCw, Undo2 } from 'lucide-react';
import { api } from '../../lib/api';
import type { Refund } from '../../lib/types';
import { formatDateTime, formatMoney, formatRelative, humanize } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { useQueryState } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Card, PageHeader } from '../../components/ui/Card';
import { DataTable, IdChip, Pagination, type Column } from '../../components/ui/Data';
import { EmptyState, ErrorState, SkeletonRows } from '../../components/ui/Feedback';
import { StatusBadge } from '../../components/ui/Badge';
import { ConnectorName } from '../../components/ui/Brand';
import { IconButton } from '../../components/ui/Button';

const FILTERS = [
  { value: '', label: 'All' },
  { value: 'PENDING', label: 'Pending' },
  { value: 'SUCCEEDED', label: 'Succeeded' },
  { value: 'FAILED', label: 'Failed' },
];

const PAGE_SIZE = 25;

export default function RefundsPage() {
  const navigate = useNavigate();
  const { can } = useAuth();
  const toast = useToast();
  const queryClient = useQueryClient();
  const { values, page, set } = useQueryState(['status'] as const);

  const refunds = useQuery({
    queryKey: ['refunds', values.status, page],
    queryFn: () => api.refunds.list({ status: values.status || undefined, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    refetchInterval: 30_000,
  });

  const sync = useMutation({
    mutationFn: (id: string) => api.refunds.sync(id),
    onSuccess: (r) => {
      toast.success('Refund synced', `Status: ${humanize(r.status)}`);
      void queryClient.invalidateQueries({ queryKey: ['refunds'] });
    },
    onError: (e) => toast.error(e, 'Could not sync the refund'),
  });

  const columns: Column<Refund>[] = [
    { key: 'amount', header: 'Amount', cell: (r) => <span className="font-semibold tabular">{formatMoney(r.amount, r.currency)}</span> },
    { key: 'status', header: 'Status', cell: (r) => <StatusBadge status={r.status} /> },
    {
      key: 'payment',
      header: 'Payment',
      cell: (r) => <IdChip value={r.paymentId} />,
    },
    { key: 'gateway', header: 'Gateway', hideBelow: 'md', cell: (r) => <ConnectorName code={r.connector} /> },
    {
      key: 'reason',
      header: 'Reason',
      hideBelow: 'lg',
      cell: (r) => (
        <div className="max-w-[240px]">
          <div className="truncate text-ink-2">{r.reason ? humanize(r.reason) : '—'}</div>
          {r.failureMessage && <div className="truncate text-[12px] text-bad-text">{r.failureMessage}</div>}
        </div>
      ),
    },
    { key: 'by', header: 'Requested by', hideBelow: 'xl', cell: (r) => <span className="text-ink-3">{r.createdBy ?? '—'}</span> },
    {
      key: 'created',
      header: 'Created',
      align: 'right',
      cell: (r) => (
        <div className="flex items-center justify-end gap-2">
          <span className="whitespace-nowrap text-ink-3" title={formatDateTime(r.createdAt, true)}>
            {formatRelative(r.createdAt)}
          </span>
          {r.status === 'PENDING' && can(PERMISSIONS.refundsWrite) && (
            <IconButton
              label="Check status with the gateway"
              size="sm"
              onClick={(e) => {
                e.stopPropagation();
                sync.mutate(r.id);
              }}
            >
              <RefreshCw className={clsx('h-3.5 w-3.5', sync.isPending && sync.variables === r.id && 'animate-spin')} />
            </IconButton>
          )}
        </div>
      ),
    },
  ];

  return (
    <>
      <PageHeader title="Refunds" description="Refunds are sent to the gateway that captured the payment. Pending refunds are checked automatically until the gateway settles them." />
      <div className="mb-4 flex gap-1" role="tablist" aria-label="Filter by status">
        {FILTERS.map((f) => {
          const active = values.status === f.value;
          return (
            <button
              key={f.value || 'all'}
              role="tab"
              aria-selected={active}
              onClick={() => set({ status: f.value })}
              className={clsx('relative h-8 rounded-full px-3.5 text-[13px] font-medium transition-colors', active ? 'text-ink' : 'text-ink-3 hover:text-ink-2')}
            >
              {active && <motion.span layoutId="refund-filter" className="absolute inset-0 rounded-full bg-surface shadow-card" transition={{ type: 'spring', stiffness: 500, damping: 40 }} />}
              <span className="relative">{f.label}</span>
            </button>
          );
        })}
      </div>
      <Card>
        {refunds.isError && !refunds.data ? (
          <ErrorState error={refunds.error} onRetry={() => void refunds.refetch()} />
        ) : !refunds.data ? (
          <SkeletonRows columns={6} />
        ) : refunds.data.items.length === 0 ? (
          <EmptyState icon={<Undo2 />} title={values.status ? 'No refunds with this status' : 'No refunds yet'} description="Refund a succeeded payment from its detail page, or with POST /api/v1/payments/{id}/refunds." />
        ) : (
          <>
            <DataTable columns={columns} rows={refunds.data.items} rowKey={(r) => r.id} onRowClick={(r) => navigate(`/payments/${r.paymentId}`)} dimmed={refunds.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={refunds.data.totalItems} totalPages={refunds.data.totalPages} onPage={(p) => set({ page: p })} />
          </>
        )}
      </Card>
    </>
  );
}
