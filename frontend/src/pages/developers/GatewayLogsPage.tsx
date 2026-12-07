import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RotateCw, ScrollText, Search } from 'lucide-react';
import { api } from '../../lib/api';
import type { GatewayEvent } from '../../lib/types';
import { formatDateTime, formatRelative, isUuid } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { useDebounced, usePanel, useQueryState } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { useConfirm } from '../../app/confirm';
import { Card } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Input, Select } from '../../components/ui/Form';
import { StatusBadge } from '../../components/ui/Badge';
import { ConnectorName } from '../../components/ui/Brand';
import { DataTable, DescriptionList, IdChip, JsonView, Pagination, type Column } from '../../components/ui/Data';
import { Callout, EmptyState, ErrorState, Skeleton, SkeletonRows } from '../../components/ui/Feedback';
import { Drawer } from '../../components/ui/Overlay';

const PAGE_SIZE = 25;
const STATUSES = [
  { value: 'PROCESSED', label: 'Processed' },
  { value: 'IGNORED', label: 'Ignored' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'RECEIVED', label: 'Received' },
];

/** Gateways send JSON or form-encoded bodies; show whichever this is in its most readable form. */
function parsePayload(raw: string | null): { kind: 'json'; value: unknown } | { kind: 'form'; value: [string, string][] } | { kind: 'text'; value: string } | null {
  if (!raw) return null;
  try {
    return { kind: 'json', value: JSON.parse(raw) };
  } catch {
    if (/^[^=&\s]+=[^&]*(&[^=&\s]+=[^&]*)*$/.test(raw.trim())) return { kind: 'form', value: Array.from(new URLSearchParams(raw.trim()).entries()) };
    return { kind: 'text', value: raw };
  }
}

export default function GatewayLogsPage() {
  const { can } = useAuth();
  const { values, page, set } = useQueryState(['connector', 'status', 'paymentId'] as const);
  const [paymentInput, setPaymentInput] = useState(values.paymentId);
  const debounced = useDebounced(paymentInput.trim(), 350);
  const panel = usePanel<GatewayEvent>();

  useEffect(() => {
    if (debounced === values.paymentId) return;
    if (debounced === '' || isUuid(debounced)) set({ paymentId: debounced });
  }, [debounced, values.paymentId, set]);

  const connectors = useQuery({ queryKey: ['connectors'], queryFn: api.connectors.list, enabled: can(PERMISSIONS.connectorsRead) });
  const events = useQuery({
    queryKey: ['gateway-events', values.connector, values.status, values.paymentId, page],
    queryFn: () =>
      api.gatewayEvents.list({ connector: values.connector || undefined, status: values.status || undefined, paymentId: values.paymentId || undefined, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    refetchInterval: 15_000,
  });

  const invalidPayment = paymentInput.trim() !== '' && !isUuid(paymentInput.trim());

  const columns: Column<GatewayEvent>[] = [
    { key: 'connector', header: 'Gateway', cell: (e) => <ConnectorName code={e.connector} /> },
    { key: 'type', header: 'Event', cell: (e) => <span className="font-mono text-[12.5px] text-ink">{e.eventType ?? '—'}</span> },
    { key: 'status', header: 'Status', cell: (e) => <StatusBadge status={e.status} /> },
    { key: 'payment', header: 'Payment', hideBelow: 'md', cell: (e) => (e.paymentId ? <IdChip value={e.paymentId} /> : <span className="text-ink-3">—</span>) },
    {
      key: 'error',
      header: 'Note',
      hideBelow: 'lg',
      cell: (e) => <span className="line-clamp-1 max-w-[280px] text-[12.5px] text-ink-3">{e.error ?? ''}</span>,
    },
    {
      key: 'received',
      header: 'Received',
      align: 'right',
      cell: (e) => (
        <span className="whitespace-nowrap text-ink-3" title={formatDateTime(e.receivedAt, true)}>
          {formatRelative(e.receivedAt)}
        </span>
      ),
    },
  ];

  const filtered = Boolean(values.connector || values.status || values.paymentId);

  return (
    <>
      <p className="mb-4 max-w-3xl text-[13.5px] leading-relaxed text-ink-3">
        Notifications the gateways sent to FluxPay, after their signatures were checked. Use them to debug a payment whose status looks wrong, or replay one that failed to process.
      </p>
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Select value={values.connector} onChange={(e) => set({ connector: e.target.value })} aria-label="Gateway" className="w-[170px]">
          <option value="">All gateways</option>
          {(connectors.data ?? []).map((c) => (
            <option key={c.code} value={c.code}>
              {c.displayName}
            </option>
          ))}
        </Select>
        <Select value={values.status} onChange={(e) => set({ status: e.target.value })} aria-label="Status" className="w-[150px]">
          <option value="">Any status</option>
          {STATUSES.map((s) => (
            <option key={s.value} value={s.value}>
              {s.label}
            </option>
          ))}
        </Select>
        <div className="w-full max-w-[340px]">
          <Input
            leading={<Search className="h-4 w-4" />}
            value={paymentInput}
            onChange={(e) => setPaymentInput(e.target.value)}
            placeholder="Payment ID"
            aria-label="Payment ID"
            invalid={invalidPayment}
            className="font-mono text-[12.5px]"
          />
        </div>
        {filtered && (
          <Button
            variant="ghost"
            size="sm"
            onClick={() => {
              setPaymentInput('');
              set({ connector: null, status: null, paymentId: null });
            }}
          >
            Clear filters
          </Button>
        )}
      </div>
      <Card>
        {events.isError && !events.data ? (
          <ErrorState error={events.error} onRetry={() => void events.refetch()} />
        ) : !events.data ? (
          <SkeletonRows columns={6} />
        ) : events.data.items.length === 0 ? (
          <EmptyState
            icon={<ScrollText />}
            title={filtered ? 'No matching notifications' : 'No gateway notifications yet'}
            description={
              filtered
                ? 'Try another filter.'
                : 'Add the webhook URL from each connector’s settings to its gateway dashboard. Notifications appear here as payments change.'
            }
            action={
              !filtered && (
                <Link to="/connectors" className="text-[13px] font-medium text-accent-text hover:underline">
                  Open connectors
                </Link>
              )
            }
          />
        ) : (
          <>
            <DataTable columns={columns} rows={events.data.items} rowKey={(e) => e.id} onRowClick={panel.show} dimmed={events.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={events.data.totalItems} totalPages={events.data.totalPages} onPage={(p) => set({ page: p })} />
          </>
        )}
      </Card>
      <GatewayEventDrawer key={panel.key} open={panel.open} initial={panel.value} canReplay={can(PERMISSIONS.paymentsWrite)} onClose={panel.close} />
    </>
  );
}

function GatewayEventDrawer({ open, initial, canReplay, onClose }: { open: boolean; initial: GatewayEvent | null; canReplay: boolean; onClose: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const confirm = useConfirm();
  const detail = useQuery({
    queryKey: ['gateway-event', initial?.id],
    queryFn: () => api.gatewayEvents.get(initial!.id),
    enabled: open && initial !== null,
    initialData: initial ?? undefined,
    initialDataUpdatedAt: 0,
  });
  const e = detail.data;
  const payload = useMemo(() => parsePayload(e?.payload ?? null), [e?.payload]);

  const replay = useMutation({
    mutationFn: () => api.gatewayEvents.replay(initial!.id),
    onSuccess: (result) => {
      queryClient.setQueryData(['gateway-event', initial!.id], result);
      void queryClient.invalidateQueries({ queryKey: ['gateway-events'] });
      if (result.paymentId) void queryClient.invalidateQueries({ queryKey: ['payment', result.paymentId] });
      if (result.status === 'FAILED') toast.error(new Error(result.error ?? 'Processing failed again.'), 'Replay failed');
      else toast.success('Notification replayed', result.status === 'IGNORED' ? result.error ?? 'Nothing needed to change.' : 'FluxPay processed it again.');
    },
    onError: (err) => toast.error(err, 'Could not replay'),
  });

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width="xl"
      title={e ? <ConnectorName code={e.connector} /> : 'Gateway notification'}
      description={e ? `${e.eventType ?? 'Notification'} · received ${formatDateTime(e.receivedAt, true)}` : undefined}
      headerExtra={e && <StatusBadge status={e.status} />}
      footer={
        canReplay && e?.payload ? (
          <Button
            variant="primary"
            icon={<RotateCw className="h-4 w-4" />}
            loading={replay.isPending}
            onClick={async () => {
              const ok = await confirm({
                title: 'Replay this notification?',
                description: 'FluxPay processes the stored payload again. A payment only changes if the gateway’s data calls for it, so replaying is safe to repeat.',
                confirmLabel: 'Replay',
              });
              if (ok) replay.mutate();
            }}
          >
            Replay
          </Button>
        ) : undefined
      }
    >
      {detail.isError && !e ? (
        <ErrorState error={detail.error} onRetry={() => void detail.refetch()} />
      ) : !e ? (
        <Skeleton className="h-40" />
      ) : (
        <div className="space-y-6">
          {e.error && <Callout tone={e.status === 'FAILED' ? 'bad' : 'info'}>{e.error}</Callout>}
          <DescriptionList
            columns={2}
            items={[
              { label: 'Gateway event ID', value: <span className="break-all font-mono text-[12.5px]">{e.providerEventId ?? '—'}</span> },
              { label: 'Processed', value: e.processedAt ? formatDateTime(e.processedAt, true) : 'Not yet' },
              {
                label: 'Payment',
                value: e.paymentId ? (
                  <Link to={`/payments/${e.paymentId}`} className="font-mono text-[12.5px] text-accent-text hover:underline">
                    {e.paymentId}
                  </Link>
                ) : (
                  '—'
                ),
              },
              { label: 'Refund', value: e.refundId ? <span className="font-mono text-[12.5px]">{e.refundId}</span> : '—', hidden: !e.refundId },
              { label: 'FluxPay ID', value: <span className="font-mono text-[12.5px]">{e.id}</span> },
            ]}
          />
          <section>
            <h3 className="mb-2 text-[13.5px] font-semibold">Payload</h3>
            {!payload ? (
              <p className="text-[13px] text-ink-3">No payload stored.</p>
            ) : payload.kind === 'json' ? (
              <JsonView value={payload.value} />
            ) : payload.kind === 'form' ? (
              <div className="overflow-hidden rounded-xl ring-1 ring-inset ring-line">
                <table className="w-full text-[12.5px]">
                  <tbody className="divide-y divide-line">
                    {payload.value.map(([k, v], i) => (
                      <tr key={`${k}-${i}`}>
                        <td className="w-[40%] bg-surface-2 px-3 py-2 align-top font-mono text-ink-3">{k}</td>
                        <td className="break-all px-3 py-2 font-mono text-ink-2">{v}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <pre className="max-h-[420px] overflow-auto whitespace-pre-wrap break-all rounded-xl bg-surface-2 p-4 font-mono text-[12px] text-ink-2 ring-1 ring-inset ring-line">{payload.value}</pre>
            )}
          </section>
        </div>
      )}
    </Drawer>
  );
}
