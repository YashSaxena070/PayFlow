import { useState } from 'react';
import { Link } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { ArrowRight, CircleCheck, Play, Scale } from 'lucide-react';
import { api } from '../../lib/api';
import type { CaseResolution, ReconciliationCase, ReconciliationRun } from '../../lib/types';
import { formatDateTime, formatNumber, formatRelative, humanize } from '../../lib/format';
import { PERMISSIONS, RESOLUTION_LABELS } from '../../lib/meta';
import { usePanel, useQueryState } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Card, PageHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Field, Select, Textarea } from '../../components/ui/Form';
import { DataTable, DescriptionList, IdChip, Pagination, type Column } from '../../components/ui/Data';
import { Callout, EmptyState, ErrorState, SkeletonRows, errorMessage } from '../../components/ui/Feedback';
import { StatusBadge } from '../../components/ui/Badge';
import { Drawer } from '../../components/ui/Overlay';
import { NumberTicker } from '../../components/ui/Brand';

const PAGE_SIZE = 25;

export default function ReconciliationPage() {
  const { can } = useAuth();
  const toast = useToast();
  const queryClient = useQueryClient();
  const { values, page, set } = useQueryState(['status', 'type'] as const);
  const status = values.status || 'OPEN';
  const panel = usePanel<ReconciliationCase>();
  const selected = panel.value;
  const [lastRun, setLastRun] = useState<ReconciliationRun | null>(null);

  const summary = useQuery({ queryKey: ['reconciliation', 'summary'], queryFn: api.reconciliation.summary, refetchInterval: 60_000 });
  const cases = useQuery({
    queryKey: ['reconciliation', 'cases', status, values.type, page],
    queryFn: () => api.reconciliation.cases({ status: status === 'ALL' ? undefined : status, type: values.type || undefined, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });

  const run = useMutation({
    mutationFn: api.reconciliation.run,
    onSuccess: (result) => {
      setLastRun(result);
      void queryClient.invalidateQueries({ queryKey: ['reconciliation'] });
      void queryClient.invalidateQueries({ queryKey: ['payments'] });
      toast.success('Reconciliation finished', `${result.paymentsChanged + result.refundsChanged} updated from the gateways.`);
    },
    onError: (e) => toast.error(e, 'Reconciliation failed'),
  });

  const columns: Column<ReconciliationCase>[] = [
    {
      key: 'type',
      header: 'Case',
      cell: (c) => (
        <div className="max-w-[320px]">
          <div className="font-medium text-ink">{c.typeLabel}</div>
          {c.details && <div className="truncate text-[12px] text-ink-3">{c.details}</div>}
        </div>
      ),
    },
    {
      key: 'statuses',
      header: 'FluxPay → gateway',
      hideBelow: 'md',
      cell: (c) => (
        <span className="inline-flex items-center gap-1.5 font-mono text-[12px] text-ink-2">
          {c.expectedStatus ?? '—'} <ArrowRight className="h-3 w-3 text-ink-3" /> {c.providerStatus ?? '—'}
        </span>
      ),
    },
    { key: 'payment', header: 'Payment', hideBelow: 'sm', cell: (c) => <IdChip value={c.paymentId} /> },
    { key: 'status', header: 'Status', cell: (c) => <StatusBadge status={c.status} /> },
    {
      key: 'opened',
      header: 'Opened',
      align: 'right',
      cell: (c) => (
        <span className="whitespace-nowrap text-ink-3" title={formatDateTime(c.createdAt, true)}>
          {formatRelative(c.createdAt)}
        </span>
      ),
    },
  ];

  const resolutionsFor = (type: string): CaseResolution[] => summary.data?.openByType.find((t) => t.type === type)?.resolutions ?? [];

  return (
    <>
      <PageHeader
        title="Reconciliation"
        description="FluxPay continuously compares every payment and refund with what the gateways report. When they disagree and the answer isn’t clear, a case lands here for a person to decide."
        actions={
          can(PERMISSIONS.reconciliationManage) && (
            <Button variant="secondary" icon={<Play className="h-4 w-4" />} loading={run.isPending} onClick={() => run.mutate()}>
              Run now
            </Button>
          )
        }
      />

      <div className="mb-5 grid gap-4 md:grid-cols-[minmax(220px,280px)_1fr]">
        <Card className="relative overflow-hidden p-5">
          <div className="text-[12.5px] font-medium text-ink-3">Open cases</div>
          <div className="mt-1.5 text-[44px] font-semibold leading-none tracking-[-0.035em]">
            {summary.data ? <NumberTicker value={summary.data.open} format={(v) => formatNumber(Math.round(v))} /> : '—'}
          </div>
          <div className="mt-3 flex items-center gap-1.5 text-[12.5px] text-ink-3">
            {summary.data && summary.data.open === 0 ? (
              <>
                <CircleCheck className="h-3.5 w-3.5 text-good-text" /> Everything matches
              </>
            ) : (
              'Waiting for a decision'
            )}
          </div>
        </Card>
        <Card className="p-5">
          <div className="text-[12.5px] font-medium text-ink-3">By type</div>
          {summary.data && summary.data.openByType.length > 0 ? (
            <div className="mt-3 flex flex-wrap gap-2">
              {summary.data.openByType.map((t) => (
                <button
                  key={t.type}
                  onClick={() => set({ type: values.type === t.type ? null : t.type, status: null })}
                  className={clsx(
                    'inline-flex items-center gap-2 rounded-lg px-3 py-2 text-[13px] ring-1 ring-inset transition-colors',
                    values.type === t.type ? 'bg-accent/10 text-accent-text ring-accent/40' : 'bg-surface-2 text-ink-2 ring-line hover:ring-line-strong',
                  )}
                >
                  {t.label}
                  <span className="rounded-full bg-warn/20 px-1.5 text-[11.5px] font-semibold text-warn-text tabular">{t.count}</span>
                </button>
              ))}
            </div>
          ) : (
            <p className="mt-3 text-[13px] text-ink-3">No open cases. Stale attempts, amount or status mismatches, duplicate captures and stuck refunds appear here.</p>
          )}
          <AnimatePresence>
            {lastRun && (
              <motion.div initial={{ opacity: 0, height: 0 }} animate={{ opacity: 1, height: 'auto' }} exit={{ opacity: 0, height: 0 }} className="overflow-hidden">
                <div className="mt-4 grid grid-cols-2 gap-3 border-t border-line pt-4 text-[12.5px] sm:grid-cols-4">
                  {[
                    ['Payments checked', lastRun.paymentsChecked],
                    ['Payments updated', lastRun.paymentsChanged],
                    ['Refunds checked', lastRun.refundsChecked],
                    ['Refunds updated', lastRun.refundsChanged],
                  ].map(([label, value]) => (
                    <div key={label as string}>
                      <div className="text-ink-3">{label}</div>
                      <div className="mt-0.5 text-[16px] font-semibold tabular">{formatNumber(value as number)}</div>
                    </div>
                  ))}
                </div>
              </motion.div>
            )}
          </AnimatePresence>
        </Card>
      </div>

      <Card>
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          {(['OPEN', 'RESOLVED', 'ALL'] as const).map((s) => (
            <button
              key={s}
              onClick={() => set({ status: s === 'OPEN' ? null : s })}
              className={clsx('relative h-8 rounded-full px-3.5 text-[13px] font-medium transition-colors', status === s ? 'text-ink' : 'text-ink-3 hover:text-ink-2')}
            >
              {status === s && <motion.span layoutId="case-status" className="absolute inset-0 rounded-full bg-surface-3" transition={{ type: 'spring', stiffness: 500, damping: 40 }} />}
              <span className="relative">{humanize(s)}</span>
            </button>
          ))}
          {values.type && (
            <Button variant="ghost" size="sm" onClick={() => set({ type: null })}>
              Clear type filter
            </Button>
          )}
        </div>
        {cases.isError && !cases.data ? (
          <ErrorState error={cases.error} onRetry={() => void cases.refetch()} />
        ) : !cases.data ? (
          <SkeletonRows columns={5} />
        ) : cases.data.items.length === 0 ? (
          <EmptyState icon={<Scale />} title={status === 'OPEN' ? 'No open cases' : 'No cases'} description={status === 'OPEN' ? 'Every payment agrees with its gateway.' : undefined} />
        ) : (
          <>
            <DataTable columns={columns} rows={cases.data.items} rowKey={(c) => c.id} onRowClick={panel.show} dimmed={cases.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={cases.data.totalItems} totalPages={cases.data.totalPages} onPage={(p) => set({ page: p })} />
          </>
        )}
      </Card>

      <CaseDrawer
        key={panel.key}
        open={panel.open}
        reconciliationCase={selected}
        resolutions={selected ? resolutionsFor(selected.type) : []}
        canResolve={can(PERMISSIONS.reconciliationManage)}
        onClose={panel.close}
      />
    </>
  );
}

function CaseDrawer({
  open,
  reconciliationCase: c,
  resolutions,
  canResolve,
  onClose,
}: {
  open: boolean;
  reconciliationCase: ReconciliationCase | null;
  resolutions: CaseResolution[];
  canResolve: boolean;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [resolution, setResolution] = useState<CaseResolution | ''>('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);

  const resolve = useMutation({
    mutationFn: () => api.reconciliation.resolve(c!.id, resolution as CaseResolution, reason.trim() || undefined),
    onSuccess: () => {
      toast.success('Case resolved');
      void queryClient.invalidateQueries({ queryKey: ['reconciliation'] });
      void queryClient.invalidateQueries({ queryKey: ['payment', c!.paymentId] });
      void queryClient.invalidateQueries({ queryKey: ['payments'] });
      onClose();
    },
    onError: (e) => setError(errorMessage(e)),
  });

  return (
    <Drawer
      open={open && c !== null}
      onClose={onClose}
      title={c?.typeLabel ?? 'Case'}
      description={c ? `Opened ${formatDateTime(c.createdAt)}` : undefined}
      footer={
        c?.status === 'OPEN' && canResolve ? (
          <>
            <Button variant="ghost" onClick={onClose}>
              Close
            </Button>
            <Button variant="primary" disabled={!resolution || reason.trim().length < 3} loading={resolve.isPending} onClick={() => resolve.mutate()}>
              Resolve case
            </Button>
          </>
        ) : undefined
      }
    >
      {c && (
        <div className="space-y-5">
          {c.details && <Callout tone={c.status === 'OPEN' ? 'warn' : 'info'}>{c.details}</Callout>}
          <DescriptionList
            items={[
              { label: 'Status', value: <StatusBadge status={c.status} /> },
              {
                label: 'Payment',
                value: (
                  <Link to={`/payments/${c.paymentId}`} className="font-mono text-[12.5px] text-accent-text hover:underline">
                    {c.paymentId.slice(0, 13)}…
                  </Link>
                ),
              },
              { label: 'Refund', value: <IdChip value={c.refundId ?? ''} />, hidden: !c.refundId },
              { label: 'FluxPay status', value: <span className="font-mono text-[12.5px]">{c.expectedStatus ?? '—'}</span> },
              { label: 'Gateway status', value: <span className="font-mono text-[12.5px]">{c.providerStatus ?? '—'}</span> },
              { label: 'Resolution', value: c.resolution ? RESOLUTION_LABELS[c.resolution]?.label ?? humanize(c.resolution) : '—', hidden: !c.resolution },
              { label: 'Note', value: c.resolutionReason, hidden: !c.resolutionReason },
              { label: 'Resolved by', value: c.resolvedBy, hidden: !c.resolvedBy },
              { label: 'Resolved', value: formatDateTime(c.resolvedAt), hidden: !c.resolvedAt },
            ]}
          />
          {c.status === 'OPEN' && canResolve && (
            <div className="space-y-4 border-t border-line pt-5">
              <h3 className="text-[14px] font-semibold">Decide</h3>
              {error && <Callout tone="bad">{error}</Callout>}
              <div className="space-y-2">
                {resolutions.map((r) => (
                  <label
                    key={r}
                    className={clsx(
                      'flex cursor-pointer items-start gap-3 rounded-xl p-3.5 ring-1 ring-inset transition-colors',
                      resolution === r ? 'bg-accent/[0.06] ring-accent/50' : 'ring-line hover:ring-line-strong',
                    )}
                  >
                    <input type="radio" name="resolution" value={r} checked={resolution === r} onChange={() => setResolution(r)} className="mt-1 accent-[rgb(var(--accent))]" />
                    <span>
                      <span className="block text-[13.5px] font-medium">{RESOLUTION_LABELS[r]?.label ?? humanize(r)}</span>
                      <span className="mt-0.5 block text-[12.5px] text-ink-3">{RESOLUTION_LABELS[r]?.description}</span>
                    </span>
                  </label>
                ))}
                {resolutions.length === 0 && <Select disabled><option>No actions available</option></Select>}
              </div>
              <Field label="Note for the audit log" htmlFor="case-reason" hint="Explain what you checked, for example the gateway dashboard or a bank statement.">
                <Textarea id="case-reason" value={reason} onChange={(e) => setReason(e.target.value)} rows={3} maxLength={500} placeholder="Confirmed in the gateway dashboard that the payment was captured." />
              </Field>
            </div>
          )}
        </div>
      )}
    </Drawer>
  );
}
