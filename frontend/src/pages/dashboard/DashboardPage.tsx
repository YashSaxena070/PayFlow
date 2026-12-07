import { useCallback, useMemo } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion, type Variants } from 'framer-motion';
import { ArrowRight, CircleCheck, CircleX, CreditCard, Plus, RefreshCw, Scale, Undo2 } from 'lucide-react';
import { api } from '../../lib/api';
import type { AnalyticsOverview } from '../../lib/types';
import { formatDuration, formatMoney, formatNumber, formatPercent, formatRelative, humanize, methodLabel } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { useQueryState } from '../../lib/hooks';
import { useAuth, useSession } from '../../app/auth';
import { Card, CardHeader, PageHeader } from '../../components/ui/Card';
import { ButtonLink, IconButton } from '../../components/ui/Button';
import { SegmentedControl, Select } from '../../components/ui/Form';
import { EmptyState, ErrorState, Skeleton } from '../../components/ui/Feedback';
import { StatusBadge } from '../../components/ui/Badge';
import { ConnectorName, NumberTicker } from '../../components/ui/Brand';
import { TimeSeriesChart } from '../../components/charts/TimeSeriesChart';
import { Meter, RankedBars } from '../../components/charts/Mini';
import { ChartPanel, Delta, StatTile, relativeChange } from './widgets';
import { Onboarding } from './Onboarding';

const RANGES = [
  { value: '24h', label: '24h', comparison: 'previous 24 hours' },
  { value: '7d', label: '7 days', comparison: 'previous 7 days' },
  { value: '30d', label: '30 days', comparison: 'previous 30 days' },
  { value: '90d', label: '90 days', comparison: 'previous 90 days' },
] as const;

const TIMEZONE = Intl.DateTimeFormat().resolvedOptions().timeZone;

function greeting(): string {
  const hour = new Date().getHours();
  return hour < 5 ? 'Good evening' : hour < 12 ? 'Good morning' : hour < 18 ? 'Good afternoon' : 'Good evening';
}

export default function DashboardPage() {
  const session = useSession();
  const { can } = useAuth();
  const { values, set } = useQueryState(['range', 'currency'] as const);
  const range = RANGES.find((r) => r.value === values.range) ?? RANGES[1];

  const overview = useQuery({
    queryKey: ['analytics', range.value, values.currency, TIMEZONE],
    queryFn: () => api.analytics.overview({ range: range.value, timezone: TIMEZONE, currency: values.currency || undefined }),
    placeholderData: keepPreviousData,
    refetchInterval: 60_000,
  });

  const firstName = session.user.fullName.split(' ')[0] || session.user.fullName;

  return (
    <>
      <PageHeader
        eyebrow={session.merchant.name}
        title={`${greeting()}, ${firstName}`}
        description="Here’s how your payments are performing."
        actions={
          can(PERMISSIONS.paymentsWrite) && (
            <ButtonLink to="/payments?new=1" variant="primary" icon={<Plus className="h-4 w-4" />}>
              Create payment
            </ButtonLink>
          )
        }
      />

      <Onboarding />

      {/* One filter row scopes everything below it. */}
      <div className="mb-5 flex flex-wrap items-center gap-3">
        <SegmentedControl layoutId="dashboard-range" value={range.value} onChange={(value) => set({ range: value === '7d' ? null : value })} options={RANGES.map((r) => ({ value: r.value, label: r.label }))} />
        {overview.data && overview.data.currencies.length > 1 && (
          <Select value={overview.data.currency ?? ''} onChange={(e) => set({ currency: e.target.value })} className="w-28" aria-label="Currency">
            {overview.data.currencies.map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))}
          </Select>
        )}
        <div className="ml-auto flex items-center gap-2 text-[12.5px] text-ink-3">
          {overview.dataUpdatedAt > 0 && <span>Updated {formatRelative(new Date(overview.dataUpdatedAt).toISOString())}</span>}
          <IconButton label="Refresh" size="sm" onClick={() => void overview.refetch()}>
            <RefreshCw className={clsx('h-3.5 w-3.5', overview.isFetching && 'animate-spin')} />
          </IconButton>
        </div>
      </div>

      {overview.isError && !overview.data ? (
        <Card>
          <ErrorState error={overview.error} onRetry={() => void overview.refetch()} />
        </Card>
      ) : !overview.data ? (
        <DashboardSkeleton />
      ) : (
        <Overview data={overview.data} comparison={range.comparison} dimmed={overview.isPlaceholderData} />
      )}
    </>
  );
}

function Overview({ data, comparison, dimmed }: { data: AnalyticsOverview; comparison: string; dimmed: boolean }) {
  const { can } = useAuth();
  const navigate = useNavigate();
  const currency = data.currency;
  const { totals, previous } = data;
  const money = useCallback((v: number) => formatMoney(Math.round(v), currency ?? 'USD'), [currency]);
  const compactMoney = useCallback((v: number) => formatMoney(Math.round(v), currency ?? 'USD', { compact: true }), [currency]);
  const hourly = data.window.granularity === 'hour';

  const formatTime = useCallback(
    (t: number, mode: 'tick' | 'tooltip') => {
      const date = new Date(t);
      if (hourly) {
        if (mode === 'tick') return date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
        const end = new Date(t + 3_600_000);
        return `${date.toLocaleDateString(undefined, { month: 'short', day: 'numeric' })}, ${date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })} – ${end.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })}`;
      }
      return mode === 'tick'
        ? date.toLocaleDateString(undefined, { month: 'short', day: 'numeric' })
        : date.toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric', year: 'numeric' });
    },
    [hourly],
  );

  const series = data.series;
  const volumePoints = useMemo(() => series.map((p) => ({ t: new Date(p.start).getTime(), value: p.volumeMinor })), [series]);
  const approvalPoints = useMemo(
    () => series.map((p) => ({ t: new Date(p.start).getTime(), value: p.succeeded + p.failed > 0 ? p.succeeded / (p.succeeded + p.failed) : null })),
    [series],
  );
  const noActivity = totals.payments === 0 && previous.payments === 0;

  return (
    <motion.div className="space-y-5" initial="hidden" animate="show" variants={{ hidden: {}, show: { transition: { staggerChildren: 0.06 } } }}>
      {/* Hero + KPI row */}
      <motion.div variants={fadeUp} className="grid gap-4 lg:grid-cols-[1.35fr_1fr_1fr] xl:grid-cols-[1.5fr_1fr_1fr_1fr]">
        <Card className={clsx('relative overflow-hidden p-5 transition-opacity lg:row-span-2 xl:row-span-1', dimmed && 'opacity-60')}>
          <div className="pointer-events-none absolute -right-16 -top-20 h-56 w-56 rounded-full opacity-40 blur-3xl" style={{ background: 'radial-gradient(circle, rgb(var(--accent) / 0.4), transparent 70%)' }} aria-hidden="true" />
          <div className="relative">
            <div className="text-[12.5px] font-medium text-ink-3">Net volume{currency ? ` · ${currency}` : ''}</div>
            <div className="mt-2 text-[44px] font-semibold leading-none tracking-[-0.035em] text-ink sm:text-[52px]">
              {currency ? <NumberTicker value={totals.netVolumeMinor} format={money} /> : <span className="text-ink-3">—</span>}
            </div>
            <div className="mt-3">
              <Delta change={relativeChange(totals.netVolumeMinor, previous.netVolumeMinor)} comparison={comparison} />
            </div>
            <div className="mt-5 grid grid-cols-2 gap-4 border-t border-line pt-4 text-[13px]">
              <div>
                <div className="text-ink-3">Gross</div>
                <div className="mt-0.5 font-semibold text-ink">{currency ? formatMoney(totals.grossVolumeMinor, currency) : '—'}</div>
              </div>
              <div>
                <div className="text-ink-3">Refunded</div>
                <div className="mt-0.5 font-semibold text-ink">{currency ? formatMoney(totals.refundedMinor, currency) : '—'}</div>
              </div>
            </div>
          </div>
        </Card>
        <StatTile
          label="Payments"
          value={totals.payments}
          format={(v) => formatNumber(Math.round(v))}
          delta={<Delta change={relativeChange(totals.payments, previous.payments)} comparison={comparison} />}
          spark={series.map((p) => p.payments)}
          dimmed={dimmed}
        />
        <StatTile
          label="Success rate"
          value={totals.successRate}
          format={(v) => formatPercent(v)}
          delta={
            <Delta change={totals.successRate !== null && previous.successRate !== null ? totals.successRate - previous.successRate : null} mode="points" comparison={comparison} />
          }
          footnote={`${formatNumber(totals.succeeded)} succeeded of ${formatNumber(totals.succeeded + totals.failed + totals.abandoned)} completed`}
          dimmed={dimmed}
        />
        <StatTile
          label="Failed payments"
          value={totals.failed}
          format={(v) => formatNumber(Math.round(v))}
          delta={<Delta change={relativeChange(totals.failed, previous.failed)} goodWhen="down" comparison={comparison} />}
          spark={series.map((p) => p.failed)}
          footnote={totals.abandoned > 0 ? `${formatNumber(totals.abandoned)} abandoned or expired` : undefined}
          dimmed={dimmed}
        />
      </motion.div>

      {noActivity && (
        <motion.div variants={fadeUp}>
          <Card>
            <EmptyState
              icon={<CreditCard />}
              title="No payments in this period"
              description="Once payments start flowing, volume, success rates and gateway performance show up here."
              action={
                can(PERMISSIONS.paymentsWrite) ? (
                  <ButtonLink to="/payments?new=1" variant="primary" icon={<Plus className="h-4 w-4" />}>
                    Create a payment
                  </ButtonLink>
                ) : undefined
              }
            />
          </Card>
        </motion.div>
      )}

      {!noActivity && (
        <>
          <motion.div variants={fadeUp} className="grid gap-4 xl:grid-cols-2">
            <ChartPanel
              id="volume"
              title="Gross volume"
              subtitle={`Succeeded payments in ${currency ?? 'the selected currency'}, by ${hourly ? 'hour' : 'day'}`}
              chart={
                <TimeSeriesChart
                  points={volumePoints}
                  label="Gross volume"
                  formatValue={money}
                  formatTick={compactMoney}
                  formatTime={formatTime}
                  dimmed={dimmed}
                  extraRows={(i) => [
                    { label: 'Payments', value: formatNumber(series[i].payments) },
                    { label: 'Succeeded', value: formatNumber(series[i].succeeded) },
                    { label: 'Failed', value: formatNumber(series[i].failed) },
                  ]}
                />
              }
              table={{ headers: [hourly ? 'Hour' : 'Day', 'Gross volume'], rows: volumePoints.map((p) => [formatTime(p.t, 'tooltip'), money(p.value)]) }}
            />
            <ChartPanel
              id="approval"
              title="Approval rate"
              subtitle="Succeeded ÷ (succeeded + failed). Gaps mark periods with no completed payments."
              chart={
                <TimeSeriesChart
                  points={approvalPoints}
                  label="Approval rate"
                  variant="line"
                  yMax={1}
                  formatValue={(v) => formatPercent(v)}
                  formatTick={(v) => formatPercent(v, 0)}
                  formatTime={formatTime}
                  dimmed={dimmed}
                  extraRows={(i) => [
                    { label: 'Succeeded', value: formatNumber(series[i].succeeded) },
                    { label: 'Failed', value: formatNumber(series[i].failed) },
                  ]}
                />
              }
              table={{
                headers: [hourly ? 'Hour' : 'Day', 'Approval rate'],
                rows: approvalPoints.map((p) => [formatTime(p.t, 'tooltip'), p.value === null ? '—' : formatPercent(p.value)]),
              }}
            />
          </motion.div>

          <motion.div variants={fadeUp} className="grid gap-4 xl:grid-cols-[1.6fr_1fr]">
            <Card className={clsx('transition-opacity', dimmed && 'opacity-60')}>
              <CardHeader title="Gateway performance" description="Attempts routed to each connector in this period." />
              {data.connectors.length === 0 ? (
                <EmptyState compact title="No gateway attempts yet" description="Attempts appear here once payments are routed." />
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full text-[13.5px]">
                    <thead>
                      <tr className="border-b border-line text-left text-[11.5px] uppercase tracking-[0.06em] text-ink-3">
                        <th className="px-5 py-2.5 font-medium">Connector</th>
                        <th className="px-4 py-2.5 text-right font-medium">Attempts</th>
                        <th className="w-[30%] px-4 py-2.5 font-medium">Success rate</th>
                        <th className="px-4 py-2.5 text-right font-medium">Volume</th>
                        <th className="px-5 py-2.5 text-right font-medium">Avg latency</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.connectors.map((row) => (
                        <tr key={row.connector} className="border-b border-line last:border-b-0">
                          <td className="px-5 py-3">
                            <ConnectorName code={row.connector} />
                          </td>
                          <td className="px-4 py-3 text-right tabular">{formatNumber(row.attempts)}</td>
                          <td className="px-4 py-3">
                            <div className="flex items-center gap-3">
                              <Meter ratio={row.successRate} label={`${row.name} success rate`} className="flex-1" />
                              <span className="w-12 text-right tabular text-ink">{formatPercent(row.successRate)}</span>
                            </div>
                          </td>
                          <td className="px-4 py-3 text-right tabular">{currency ? formatMoney(row.volumeMinor, currency, { compact: true }) : '—'}</td>
                          <td className="px-5 py-3 text-right tabular text-ink-2">{formatDuration(row.averageLatencyMs)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Card>

            <Card className={clsx('transition-opacity', dimmed && 'opacity-60')}>
              <CardHeader title="Payment methods" description="Payments by method, with success rate." />
              <div className="p-5">
                {data.methods.length === 0 ? (
                  <p className="text-[13px] text-ink-3">No payments yet.</p>
                ) : (
                  <RankedBars
                    rows={[...data.methods]
                      .sort((a, b) => b.payments - a.payments)
                      .slice(0, 6)
                      .map((m) => ({ key: m.method, label: methodLabel(m.method), value: m.payments, display: formatNumber(m.payments), secondary: formatPercent(m.successRate) }))}
                  />
                )}
              </div>
            </Card>
          </motion.div>

          <motion.div variants={fadeUp} className="grid gap-4 lg:grid-cols-2 xl:grid-cols-[1fr_1fr_1.2fr]">
            <Card className={clsx('transition-opacity', dimmed && 'opacity-60')}>
              <CardHeader title="Top decline reasons" description="Why gateways declined attempts." />
              <div className="p-5">
                {data.declines.length === 0 ? (
                  <div className="flex items-center gap-2 text-[13px] text-ink-3">
                    <CircleCheck className="h-4 w-4 text-good-text" /> No declines in this period.
                  </div>
                ) : (
                  <RankedBars rows={data.declines.map((d) => ({ key: d.code, label: d.message || humanize(d.code), value: d.count, display: formatNumber(d.count), secondary: d.code }))} />
                )}
              </div>
            </Card>

            <div className="grid gap-4">
              <Card className="p-5">
                <div className="flex items-start justify-between">
                  <div>
                    <div className="text-[12.5px] font-medium text-ink-3">Refunds</div>
                    <div className="mt-1 text-[22px] font-semibold tracking-[-0.02em]">{currency ? formatMoney(data.refunds.amountMinor, currency) : formatNumber(data.refunds.count)}</div>
                  </div>
                  <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-surface-3 text-ink-2">
                    <Undo2 className="h-4 w-4" />
                  </span>
                </div>
                <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[12.5px] text-ink-3">
                  <span>{formatNumber(data.refunds.count)} total</span>
                  <span className="inline-flex items-center gap-1">
                    <CircleCheck className="h-3.5 w-3.5 text-good-text" /> {formatNumber(data.refunds.succeeded)} succeeded
                  </span>
                  {data.refunds.pending > 0 && <span>{formatNumber(data.refunds.pending)} pending</span>}
                  {data.refunds.failed > 0 && (
                    <span className="inline-flex items-center gap-1">
                      <CircleX className="h-3.5 w-3.5 text-bad-text" /> {formatNumber(data.refunds.failed)} failed
                    </span>
                  )}
                </div>
              </Card>
              <Card className="p-5">
                <div className="flex items-start justify-between">
                  <div>
                    <div className="text-[12.5px] font-medium text-ink-3">Open reconciliation cases</div>
                    <div className="mt-1 text-[22px] font-semibold tracking-[-0.02em]">{formatNumber(data.openCases)}</div>
                  </div>
                  <span className={clsx('flex h-9 w-9 items-center justify-center rounded-xl', data.openCases > 0 ? 'bg-warn/15 text-warn-text' : 'bg-good/10 text-good-text')}>
                    <Scale className="h-4 w-4" />
                  </span>
                </div>
                <p className="mt-2 text-[12.5px] text-ink-3">
                  {data.openCases > 0 ? 'Payments where FluxPay and a gateway disagree and need a decision.' : 'Every payment matches what the gateways report.'}
                </p>
                {data.openCases > 0 && can(PERMISSIONS.reconciliationRead) && (
                  <Link to="/reconciliation" className="mt-3 inline-flex items-center gap-1 text-[13px] font-medium text-accent-text hover:underline">
                    Review cases <ArrowRight className="h-3.5 w-3.5" />
                  </Link>
                )}
              </Card>
            </div>

            {can(PERMISSIONS.paymentsRead) && <RecentPayments onOpen={(id) => navigate(`/payments/${id}`)} />}
          </motion.div>
        </>
      )}
    </motion.div>
  );
}

const fadeUp: Variants = {
  hidden: { opacity: 0, y: 12 },
  show: { opacity: 1, y: 0, transition: { duration: 0.45, ease: [0.16, 1, 0.3, 1] } },
};

function RecentPayments({ onOpen }: { onOpen: (id: string) => void }) {
  const recent = useQuery({ queryKey: ['payments', 'recent'], queryFn: () => api.payments.list({ size: 6 }), refetchInterval: 30_000 });
  return (
    <Card className="lg:col-span-2 xl:col-span-1">
      <CardHeader
        title="Recent payments"
        actions={
          <Link to="/payments" className="text-[13px] font-medium text-accent-text hover:underline">
            View all
          </Link>
        }
      />
      {recent.isLoading ? (
        <div className="space-y-3 p-5">
          {Array.from({ length: 5 }).map((_, i) => (
            <Skeleton key={i} className="h-8" />
          ))}
        </div>
      ) : recent.data && recent.data.items.length > 0 ? (
        <ul className="divide-y divide-line">
          {recent.data.items.map((p) => (
            <li key={p.id}>
              <button onClick={() => onOpen(p.id)} className="flex w-full items-center gap-3 px-5 py-2.5 text-left transition-colors hover:bg-surface-2">
                <div className="min-w-0 flex-1">
                  <div className="text-[13.5px] font-semibold tabular">{formatMoney(p.amount, p.currency)}</div>
                  <div className="truncate text-[12px] text-ink-3">
                    {p.customer?.email || p.orderId || p.id.slice(0, 8)} · {formatRelative(p.createdAt)}
                  </div>
                </div>
                <StatusBadge status={p.status} />
              </button>
            </li>
          ))}
        </ul>
      ) : (
        <EmptyState compact title="No payments yet" />
      )}
    </Card>
  );
}

function DashboardSkeleton() {
  return (
    <div className="space-y-5">
      <div className="grid gap-4 lg:grid-cols-[1.35fr_1fr_1fr] xl:grid-cols-[1.5fr_1fr_1fr_1fr]">
        <Card className="space-y-4 p-5">
          <Skeleton className="h-3 w-24" />
          <Skeleton className="h-12 w-56" />
          <Skeleton className="h-3 w-40" />
        </Card>
        {[0, 1, 2].map((i) => (
          <Card key={i} className="space-y-3 p-4">
            <Skeleton className="h-3 w-20" />
            <Skeleton className="h-7 w-28" />
            <Skeleton className="h-9 w-full" />
          </Card>
        ))}
      </div>
      <div className="grid gap-4 xl:grid-cols-2">
        {[0, 1].map((i) => (
          <Card key={i} className="space-y-4 p-5">
            <Skeleton className="h-4 w-32" />
            <Skeleton className="h-[220px] w-full" />
          </Card>
        ))}
      </div>
    </div>
  );
}
