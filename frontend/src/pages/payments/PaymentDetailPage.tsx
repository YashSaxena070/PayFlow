import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import {
  ArrowLeft,
  ArrowRight,
  Ban,
  CircleDot,
  Copy,
  CreditCard,
  ExternalLink,
  RefreshCw,
  Route,
  Scale,
  ScrollText,
  Undo2,
  Zap,
} from 'lucide-react';
import { api, isApiError } from '../../lib/api';
import type { Attempt, Payment, TimelineEntry } from '../../lib/types';
import { OPEN_PAYMENT_STATUSES } from '../../lib/types';
import { formatDateTime, formatDuration, formatMoney, formatRelative, humanize, methodLabel } from '../../lib/format';
import { PERMISSIONS, connectorBrand } from '../../lib/meta';
import { useCopy } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { useConfirm } from '../../app/confirm';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Badge, ModeBadge, StatusBadge } from '../../components/ui/Badge';
import { ConnectorMark, ConnectorName } from '../../components/ui/Brand';
import { CopyButton, DescriptionList, IdChip, JsonView } from '../../components/ui/Data';
import { Callout, EmptyState, ErrorState, Skeleton } from '../../components/ui/Feedback';
import { Drawer } from '../../components/ui/Overlay';
import { RefundModal } from './RefundModal';

export default function PaymentDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const toast = useToast();
  const confirm = useConfirm();
  const queryClient = useQueryClient();
  const [refunding, setRefunding] = useState(false);
  const { copy } = useCopy();

  const payment = useQuery({
    queryKey: ['payment', id],
    queryFn: () => api.payments.get(id),
    refetchInterval: (query) => (query.state.data && OPEN_PAYMENT_STATUSES.includes(query.state.data.status) ? 5_000 : false),
  });
  const timeline = useQuery({ queryKey: ['payment', id, 'timeline', payment.data?.updatedAt], queryFn: () => api.payments.timeline(id), enabled: payment.isSuccess });
  const refunds = useQuery({ queryKey: ['payment', id, 'refunds', payment.data?.amountRefunded], queryFn: () => api.refunds.forPayment(id), enabled: payment.isSuccess && can(PERMISSIONS.refundsRead) });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ['payment', id] });
    void queryClient.invalidateQueries({ queryKey: ['payments'] });
  };

  const sync = useMutation({
    mutationFn: () => api.payments.sync(id),
    onSuccess: (p) => {
      queryClient.setQueryData(['payment', id], p);
      invalidate();
      toast.success('Synced with the gateway', `Status: ${humanize(p.status)}`);
    },
    onError: (e) => toast.error(e, 'Could not sync'),
  });

  const cancel = useMutation({
    mutationFn: () => api.payments.cancel(id, 'Cancelled from the dashboard'),
    onSuccess: (p) => {
      queryClient.setQueryData(['payment', id], p);
      invalidate();
      toast.success('Payment cancelled');
    },
    onError: (e) => toast.error(e, 'Could not cancel'),
  });

  if (payment.isError) {
    const notFound = isApiError(payment.error) && payment.error.status === 404;
    return (
      <Card>
        {notFound ? (
          <EmptyState icon={<CreditCard />} title="Payment not found" description="It may belong to another business, or the link is wrong." action={<Link to="/payments" className="text-[13.5px] font-medium text-accent-text hover:underline">Back to payments</Link>} />
        ) : (
          <ErrorState error={payment.error} onRetry={() => void payment.refetch()} />
        )}
      </Card>
    );
  }

  if (!payment.data) return <DetailSkeleton />;
  const p = payment.data;
  const open = OPEN_PAYMENT_STATUSES.includes(p.status);
  const cancellable = p.status === 'CREATED' || p.status === 'REQUIRES_ACTION';
  const refundable = p.status === 'SUCCEEDED' && p.amountRefundable > 0 && can(PERMISSIONS.refundsWrite);

  return (
    <>
      <Link to="/payments" className="mb-4 inline-flex items-center gap-1.5 text-[13px] font-medium text-ink-3 transition-colors hover:text-ink">
        <ArrowLeft className="h-4 w-4" /> Payments
      </Link>

      <motion.header initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.4, ease: [0.16, 1, 0.3, 1] }} className="mb-6 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-3">
            <h1 className="text-[32px] font-semibold leading-none tracking-[-0.03em]">{formatMoney(p.amount, p.currency)}</h1>
            <span className="text-[15px] text-ink-3">{p.currency}</span>
            <StatusBadge status={p.status} />
            <ModeBadge mode={p.mode} />
          </div>
          <div className="mt-2.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-[13px] text-ink-3">
            {p.description && <span className="text-ink-2">{p.description}</span>}
            {p.orderId && <span className="font-mono text-[12.5px]">{p.orderId}</span>}
            <span title={formatDateTime(p.createdAt, true)}>Created {formatRelative(p.createdAt)}</span>
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          {p.checkoutUrl && (
            <Button
              variant="secondary"
              icon={<Copy className="h-4 w-4" />}
              onClick={() => {
                void copy(p.checkoutUrl!);
                toast.success('Checkout link copied', 'It contains a secret; share it only with the customer.');
              }}
            >
              Copy checkout link
            </Button>
          )}
          {can(PERMISSIONS.paymentsWrite) && (
            <Button variant="secondary" icon={<RefreshCw className={clsx('h-4 w-4', sync.isPending && 'animate-spin')} />} onClick={() => sync.mutate()} disabled={sync.isPending}>
              Sync
            </Button>
          )}
          {can(PERMISSIONS.paymentsWrite) && cancellable && (
            <Button
              variant="danger-ghost"
              icon={<Ban className="h-4 w-4" />}
              loading={cancel.isPending}
              onClick={async () => {
                const ok = await confirm({
                  title: 'Cancel this payment?',
                  description: 'The customer will no longer be able to pay with this link. This can’t be undone.',
                  confirmLabel: 'Cancel payment',
                  cancelLabel: 'Keep payment',
                  tone: 'danger',
                });
                if (ok) cancel.mutate();
              }}
            >
              Cancel
            </Button>
          )}
          {refundable && (
            <Button variant="primary" icon={<Undo2 className="h-4 w-4" />} onClick={() => setRefunding(true)}>
              Refund
            </Button>
          )}
        </div>
      </motion.header>

      {p.failureMessage && (
        <Callout tone="bad" className="mb-5" title={p.failureCode ? `Declined: ${humanize(p.failureCode)}` : 'Payment failed'}>
          {p.failureMessage}
        </Callout>
      )}
      {open && p.expiresAt && (
        <Callout tone="info" className="mb-5">
          Waiting for the customer. The checkout link expires {formatRelative(p.expiresAt)} ({formatDateTime(p.expiresAt)}). FluxPay checks the gateway automatically, so this page updates on its own.
        </Callout>
      )}

      <div className="grid gap-5 xl:grid-cols-[minmax(0,1.65fr)_minmax(300px,1fr)]">
        <div className="min-w-0 space-y-5">
          {p.routing && <RoutingCard payment={p} />}
          <AttemptsCard attempts={p.attempts ?? []} currency={p.currency} />
          <Card>
            <CardHeader title="Timeline" description="Everything that happened to this payment, oldest first." />
            {timeline.isLoading ? (
              <div className="space-y-4 p-5">
                {[0, 1, 2].map((i) => (
                  <Skeleton key={i} className="h-10" />
                ))}
              </div>
            ) : (
              <Timeline entries={timeline.data ?? []} />
            )}
          </Card>
          {can(PERMISSIONS.eventsRead) && <PaymentEvents paymentId={p.id} />}
        </div>

        <div className="min-w-0 space-y-5">
          <Card>
            <CardHeader title="Details" />
            <div className="px-5 py-1">
              <DescriptionList
                items={[
                  { label: 'Payment ID', value: <IdChip value={p.id} length={12} /> },
                  { label: 'Amount', value: formatMoney(p.amount, p.currency) },
                  { label: 'Refunded', value: formatMoney(p.amountRefunded, p.currency), hidden: p.amountRefunded === 0 },
                  { label: 'Net', value: <span className="font-semibold">{formatMoney(p.amount - p.amountRefunded, p.currency)}</span>, hidden: p.amountRefunded === 0 },
                  { label: 'Method', value: methodLabel(p.paymentMethod) },
                  { label: 'Gateway', value: <ConnectorName code={p.connector} /> },
                  { label: 'Attempts', value: p.attemptCount },
                  { label: 'Succeeded', value: formatDateTime(p.succeededAt), hidden: !p.succeededAt },
                  { label: 'Expires', value: formatDateTime(p.expiresAt), hidden: !p.expiresAt || !open },
                  { label: 'Return URL', value: <span className="break-all text-[12.5px]">{p.returnUrl}</span>, hidden: !p.returnUrl },
                  { label: 'Updated', value: formatDateTime(p.updatedAt, true) },
                ]}
              />
            </div>
          </Card>

          <Card>
            <CardHeader title="Customer" />
            <div className="px-5 py-1">
              {p.customer && (p.customer.name || p.customer.email || p.customer.phone || p.customer.id) ? (
                <DescriptionList
                  items={[
                    { label: 'Name', value: p.customer.name, hidden: !p.customer.name },
                    { label: 'Email', value: p.customer.email, hidden: !p.customer.email },
                    { label: 'Phone', value: p.customer.phone, hidden: !p.customer.phone },
                    { label: 'Customer ID', value: <span className="font-mono text-[12.5px]">{p.customer.id}</span>, hidden: !p.customer.id },
                  ]}
                />
              ) : (
                <p className="py-3 text-[13px] text-ink-3">No customer details were sent.</p>
              )}
            </div>
          </Card>

          {can(PERMISSIONS.refundsRead) && (
            <Card>
              <CardHeader
                title="Refunds"
                actions={
                  refundable && (
                    <Button size="sm" variant="secondary" onClick={() => setRefunding(true)}>
                      Refund
                    </Button>
                  )
                }
              />
              {refunds.data && refunds.data.length > 0 ? (
                <ul className="divide-y divide-line">
                  {refunds.data.map((r) => (
                    <li key={r.id} className="flex items-center gap-3 px-5 py-3">
                      <div className="min-w-0 flex-1">
                        <div className="text-[13.5px] font-semibold tabular">{formatMoney(r.amount, r.currency)}</div>
                        <div className="truncate text-[12px] text-ink-3">
                          {r.reason ? humanize(r.reason) : 'No reason'} · {formatRelative(r.createdAt)}
                        </div>
                        {r.failureMessage && <div className="mt-0.5 text-[12px] text-bad-text">{r.failureMessage}</div>}
                      </div>
                      <StatusBadge status={r.status} />
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="px-5 py-4 text-[13px] text-ink-3">{p.status === 'SUCCEEDED' ? 'No refunds yet.' : 'Refunds are available once the payment succeeds.'}</p>
              )}
            </Card>
          )}

          {p.metadata && Object.keys(p.metadata).length > 0 && (
            <Card>
              <CardHeader title="Metadata" />
              <div className="px-5 py-1">
                <DescriptionList items={Object.entries(p.metadata).map(([k, v]) => ({ label: <span className="font-mono text-[12px]">{k}</span>, value: <span className="font-mono text-[12px]">{v}</span> }))} />
              </div>
            </Card>
          )}

          {can(PERMISSIONS.eventsRead) && <GatewayWebhooks paymentId={p.id} />}
        </div>
      </div>

      {refundable && <RefundModal key={p.amountRefundable} payment={p} open={refunding} onClose={() => setRefunding(false)} />}
    </>
  );
}

function RoutingCard({ payment }: { payment: Payment }) {
  const routing = payment.routing!;
  return (
    <Card>
      <CardHeader
        icon={<Route />}
        title="Routing decision"
        description={routing.summary ?? undefined}
        actions={<Badge tone="accent">{humanize(routing.strategy)}</Badge>}
      />
      <div className="space-y-4 p-5">
        <div className="flex flex-wrap items-center gap-2 text-[12.5px] text-ink-3">
          {routing.ruleName ? (
            <>
              Rule <span className="font-medium text-ink">{routing.ruleName}</span>
              {routing.conditions && <span>· {routing.conditions}</span>}
            </>
          ) : (
            <span>Default routing (no rule matched)</span>
          )}
          {routing.requestedConnector && <Badge tone="info">Requested {connectorBrand(routing.requestedConnector).name}</Badge>}
        </div>
        <ol className="flex flex-wrap items-center gap-2">
          {routing.route.map((step, i) => (
            <motion.li key={`${step.connector}-${i}`} initial={{ opacity: 0, x: -8 }} animate={{ opacity: 1, x: 0 }} transition={{ delay: 0.08 * i }} className="flex items-center gap-2">
              {i > 0 && <ArrowRight className="h-3.5 w-3.5 text-ink-3" aria-hidden="true" />}
              <span
                className={clsx('inline-flex items-center gap-2 rounded-lg px-2.5 py-1.5 text-[13px] ring-1 ring-inset', i === 0 ? 'bg-accent/[0.08] ring-accent/30' : 'bg-surface-2 ring-line')}
                title={step.note ?? undefined}
              >
                <span className="text-[11px] font-semibold text-ink-3 tabular">{i + 1}</span>
                <ConnectorMark code={step.connector} size="xs" />
                <span className="font-medium">{connectorBrand(step.connector).name}</span>
              </span>
            </motion.li>
          ))}
        </ol>
        {routing.route.some((s) => s.note) && (
          <ul className="space-y-1 text-[12.5px] text-ink-3">
            {routing.route
              .filter((s) => s.note)
              .map((s) => (
                <li key={s.connector}>
                  <span className="font-medium text-ink-2">{connectorBrand(s.connector).name}:</span> {s.note}
                </li>
              ))}
          </ul>
        )}
        {routing.excluded.length > 0 && (
          <div className="rounded-xl bg-surface-2 p-3.5 ring-1 ring-inset ring-line">
            <div className="mb-2 text-[12px] font-medium uppercase tracking-[0.06em] text-ink-3">Not eligible</div>
            <ul className="space-y-1.5">
              {routing.excluded.map((e) => (
                <li key={e.connector} className="flex items-start gap-2 text-[13px]">
                  <ConnectorMark code={e.connector} size="xs" className="mt-0.5 opacity-60" />
                  <span>
                    <span className="font-medium text-ink-2">{connectorBrand(e.connector).name}</span> <span className="text-ink-3">— {e.reason}</span>
                  </span>
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
    </Card>
  );
}

function AttemptsCard({ attempts, currency }: { attempts: Attempt[]; currency: string }) {
  return (
    <Card>
      <CardHeader icon={<Zap />} title="Gateway attempts" description={attempts.length > 1 ? `${attempts.length} attempts — FluxPay failed over or the customer retried.` : undefined} />
      {attempts.length === 0 ? (
        <p className="px-5 py-4 text-[13px] text-ink-3">No gateway has been tried yet.</p>
      ) : (
        <ol className="divide-y divide-line">
          {[...attempts].reverse().map((a, i) => (
            <motion.li key={a.id} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: i * 0.05 }} className="px-5 py-4">
              <div className="flex flex-wrap items-center gap-3">
                <ConnectorMark code={a.connector} size="md" />
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-semibold">{connectorBrand(a.connector).name}</span>
                    <span className="text-[12px] text-ink-3">Attempt {a.attemptNumber}</span>
                    <ModeBadge mode={a.mode} />
                    {a.credentialSource === 'PLATFORM' && <Badge tone="neutral">Platform credentials</Badge>}
                  </div>
                  <div className="mt-0.5 text-[12.5px] text-ink-3">
                    {methodLabel(a.paymentMethod)} · {a.submittedAt ? formatDateTime(a.submittedAt, true) : 'not submitted'}
                    {a.latencyMs !== null && ` · ${formatDuration(a.latencyMs)} gateway response`}
                  </div>
                </div>
                <StatusBadge status={a.status} />
              </div>
              {(a.failureMessage || a.failureCode) && (
                <div className="mt-3 rounded-lg bg-bad/[0.06] px-3 py-2 text-[12.5px] text-bad-text ring-1 ring-inset ring-bad/15">
                  {a.failureCode && <span className="font-mono">{a.failureCode}</span>}
                  {a.failureCode && a.failureMessage && ' · '}
                  {a.failureMessage}
                </div>
              )}
              <div className="mt-3 flex flex-wrap gap-x-5 gap-y-1.5 text-[12px] text-ink-3">
                {a.providerReference && (
                  <span className="inline-flex items-center gap-1">
                    Gateway reference <span className="font-mono text-ink-2">{a.providerReference}</span>
                    <CopyButton value={a.providerReference} />
                  </span>
                )}
                {a.providerTransactionId && (
                  <span className="inline-flex items-center gap-1">
                    Transaction <span className="font-mono text-ink-2">{a.providerTransactionId}</span>
                    <CopyButton value={a.providerTransactionId} />
                  </span>
                )}
                {a.rawStatus && (
                  <span>
                    Gateway status <span className="font-mono text-ink-2">{a.rawStatus}</span>
                  </span>
                )}
                {a.completedAt && <span>Completed {formatDateTime(a.completedAt, true)}</span>}
              </div>
            </motion.li>
          ))}
        </ol>
      )}
      <span className="sr-only">Amounts in {currency}</span>
    </Card>
  );
}

const KIND_ICONS: Record<string, typeof CircleDot> = { payment: CreditCard, attempt: Zap, refund: Undo2, case: Scale };

function Timeline({ entries }: { entries: TimelineEntry[] }) {
  if (entries.length === 0) return <p className="px-5 py-4 text-[13px] text-ink-3">Nothing has happened yet.</p>;
  return (
    <ol className="relative px-5 py-4">
      {entries.map((entry, i) => {
        const Icon = KIND_ICONS[entry.kind] ?? CircleDot;
        const last = i === entries.length - 1;
        return (
          <motion.li key={`${entry.at}-${i}`} initial={{ opacity: 0, x: -6 }} animate={{ opacity: 1, x: 0 }} transition={{ delay: Math.min(i, 10) * 0.04 }} className="relative flex gap-4 pb-5 last:pb-0">
            {!last && <span className="absolute left-[15px] top-8 h-[calc(100%-24px)] w-px bg-line" aria-hidden="true" />}
            <span className="relative z-10 flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-surface-2 text-ink-2 ring-1 ring-inset ring-line">
              <Icon className="h-3.5 w-3.5" />
            </span>
            <div className="min-w-0 flex-1 pt-1">
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-[13.5px] font-medium text-ink">{entry.title}</span>
                {entry.status && <StatusBadge status={entry.status} />}
              </div>
              {entry.detail && <p className="mt-0.5 text-[12.5px] leading-relaxed text-ink-3">{entry.detail}</p>}
              <div className="mt-1 flex flex-wrap gap-x-3 text-[11.5px] text-ink-3">
                <time dateTime={entry.at}>{formatDateTime(entry.at, true)}</time>
                {entry.reference && <span className="font-mono">{entry.reference}</span>}
              </div>
            </div>
          </motion.li>
        );
      })}
    </ol>
  );
}

function PaymentEvents({ paymentId }: { paymentId: string }) {
  const [selected, setSelected] = useState<string | null>(null);
  const events = useQuery({ queryKey: ['events', 'object', paymentId], queryFn: () => api.events.list({ objectId: paymentId, size: 20 }) });
  const detail = useQuery({ queryKey: ['event', selected], queryFn: () => api.events.get(selected!), enabled: selected !== null });
  const items = events.data?.items ?? [];
  return (
    <Card>
      <CardHeader icon={<ScrollText />} title="Events" description="Notifications FluxPay produced for this payment and sent to your webhook endpoints." />
      {items.length === 0 ? (
        <p className="px-5 py-4 text-[13px] text-ink-3">{events.isLoading ? 'Loading…' : 'No events yet.'}</p>
      ) : (
        <ul className="divide-y divide-line">
          {items.map((e) => (
            <li key={e.id}>
              <button onClick={() => setSelected(e.id)} className="flex w-full items-center gap-3 px-5 py-2.5 text-left transition-colors hover:bg-surface-2">
                <span className="font-mono text-[12.5px] text-ink">{e.type}</span>
                <span className="ml-auto text-[12px] text-ink-3">{formatRelative(e.createdAt)}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      <Drawer open={selected !== null} onClose={() => setSelected(null)} title={detail.data?.type ?? 'Event'} description={detail.data?.description ?? undefined}>
        {detail.data ? (
          <div className="space-y-5">
            <DescriptionList
              items={[
                { label: 'Event ID', value: <IdChip value={detail.data.id} length={12} /> },
                { label: 'Created', value: formatDateTime(detail.data.createdAt, true) },
                { label: 'Relayed', value: detail.data.relayedAt ? formatDateTime(detail.data.relayedAt, true) : 'Waiting' },
              ]}
            />
            <div>
              <div className="label">Payload</div>
              <JsonView value={detail.data.payload} />
            </div>
            {detail.data.deliveries && detail.data.deliveries.length > 0 && (
              <div>
                <div className="label">Deliveries</div>
                <ul className="space-y-2">
                  {detail.data.deliveries.map((d) => (
                    <li key={d.id} className="flex items-center gap-3 rounded-lg bg-surface-2 px-3 py-2 ring-1 ring-inset ring-line">
                      <span className="min-w-0 flex-1 truncate font-mono text-[12px]">{d.endpointUrl}</span>
                      {d.lastResponseStatus !== null && <span className="font-mono text-[12px] text-ink-3">HTTP {d.lastResponseStatus}</span>}
                      <StatusBadge status={d.status} />
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </div>
        ) : (
          <Skeleton className="h-40" />
        )}
      </Drawer>
    </Card>
  );
}

function GatewayWebhooks({ paymentId }: { paymentId: string }) {
  const events = useQuery({ queryKey: ['gateway-events', 'payment', paymentId], queryFn: () => api.gatewayEvents.list({ paymentId, size: 10 }) });
  const items = events.data?.items ?? [];
  if (items.length === 0) return null;
  return (
    <Card>
      <CardHeader title="Gateway webhooks" description="Notifications the gateway sent FluxPay about this payment." />
      <ul className="divide-y divide-line">
        {items.map((e) => (
          <li key={e.id} className="flex items-center gap-3 px-5 py-2.5">
            <ConnectorMark code={e.connector} size="xs" />
            <div className="min-w-0 flex-1">
              <div className="truncate font-mono text-[12px] text-ink">{e.eventType ?? 'event'}</div>
              <div className="text-[11.5px] text-ink-3">{formatRelative(e.receivedAt)}</div>
            </div>
            <StatusBadge status={e.status} />
          </li>
        ))}
      </ul>
      <div className="border-t border-line px-5 py-2.5">
        <Link to={`/developers/gateway-logs?paymentId=${paymentId}`} className="inline-flex items-center gap-1 text-[12.5px] font-medium text-accent-text hover:underline">
          Open in gateway logs <ExternalLink className="h-3 w-3" />
        </Link>
      </div>
    </Card>
  );
}

function DetailSkeleton() {
  return (
    <div className="space-y-5">
      <Skeleton className="h-4 w-24" />
      <Skeleton className="h-9 w-72" />
      <div className="grid gap-5 xl:grid-cols-[1.65fr_1fr]">
        <div className="space-y-5">
          <Skeleton className="h-40 rounded-xl" />
          <Skeleton className="h-56 rounded-xl" />
        </div>
        <Skeleton className="h-72 rounded-xl" />
      </div>
    </div>
  );
}
