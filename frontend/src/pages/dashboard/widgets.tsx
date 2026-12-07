import { useState, type ReactNode } from 'react';
import clsx from 'clsx';
import { ArrowDownRight, ArrowUpRight, Minus } from 'lucide-react';
import { Card } from '../../components/ui/Card';
import { SegmentedControl } from '../../components/ui/Form';
import { NumberTicker } from '../../components/ui/Brand';
import { Sparkline } from '../../components/charts/Mini';
import { formatPercent } from '../../lib/format';

/** Relative change, or null when there is nothing to compare against. */
export function relativeChange(current: number, previous: number): number | null {
  if (previous === 0) return current === 0 ? 0 : null;
  return (current - previous) / previous;
}

export function Delta({
  change,
  goodWhen = 'up',
  mode = 'percent',
  comparison,
}: {
  change: number | null;
  goodWhen?: 'up' | 'down';
  /** percent: a relative change; points: a difference between two rates. */
  mode?: 'percent' | 'points';
  comparison: string;
}) {
  if (change === null) {
    return <span className="text-[12.5px] text-ink-3">No data for the {comparison}</span>;
  }
  const flat = Math.abs(change) < (mode === 'points' ? 0.0005 : 0.0005);
  const up = change > 0;
  const good = flat ? null : goodWhen === 'up' ? up : !up;
  const Icon = flat ? Minus : up ? ArrowUpRight : ArrowDownRight;
  const text = mode === 'points' ? `${up ? '+' : ''}${(change * 100).toFixed(1)} pts` : `${up ? '+' : ''}${formatPercent(change)}`;
  return (
    <span className="inline-flex items-center gap-1 text-[12.5px]">
      <span className={clsx('inline-flex items-center gap-0.5 font-medium', good === null ? 'text-ink-3' : good ? 'text-good-text' : 'text-bad-text')}>
        <Icon className="h-3.5 w-3.5" aria-hidden="true" />
        {flat ? 'No change' : text}
      </span>
      <span className="text-ink-3">vs {comparison}</span>
    </span>
  );
}

export function StatTile({
  label,
  value,
  format,
  delta,
  spark,
  footnote,
  dimmed,
}: {
  label: string;
  value: number | null;
  format: (value: number) => string;
  delta: ReactNode;
  spark?: number[];
  footnote?: ReactNode;
  dimmed?: boolean;
}) {
  return (
    <Card className={clsx('flex flex-col p-4 transition-opacity duration-200', dimmed && 'opacity-60')}>
      <div className="text-[12.5px] font-medium text-ink-3">{label}</div>
      <div className="mt-1.5 text-[24px] font-semibold leading-tight tracking-[-0.02em] text-ink">
        {value === null ? <span className="text-ink-3">—</span> : <NumberTicker value={value} format={format} />}
      </div>
      <div className="mt-1">{delta}</div>
      {spark && spark.length > 1 && <Sparkline values={spark} className="mt-3" />}
      {footnote && <div className="mt-2 text-[12px] text-ink-3">{footnote}</div>}
    </Card>
  );
}

/** A chart card with a table twin, so every value is readable without hovering. */
export function ChartPanel({
  title,
  subtitle,
  chart,
  table,
  id,
  className,
  action,
}: {
  title: string;
  subtitle?: ReactNode;
  chart: ReactNode;
  table: { headers: [string, string]; rows: [string, string][] };
  id: string;
  className?: string;
  action?: ReactNode;
}) {
  const [view, setView] = useState<'chart' | 'table'>('chart');
  return (
    <Card className={clsx('flex flex-col', className)}>
      <div className="flex flex-wrap items-start justify-between gap-3 px-5 pb-2 pt-4">
        <div>
          <h2 className="text-[14.5px] font-semibold text-ink">{title}</h2>
          {subtitle && <p className="mt-0.5 text-[12.5px] text-ink-3">{subtitle}</p>}
        </div>
        <div className="flex items-center gap-2">
          {action}
          <SegmentedControl
            size="sm"
            layoutId={`view-${id}`}
            value={view}
            onChange={setView}
            options={[
              { value: 'chart', label: 'Chart' },
              { value: 'table', label: 'Table' },
            ]}
          />
        </div>
      </div>
      <div className="px-3 pb-3">
        {view === 'chart' ? (
          chart
        ) : (
          <div className="max-h-[240px] overflow-auto px-2">
            <table className="w-full text-[13px]">
              <thead className="sticky top-0 bg-surface">
                <tr className="border-b border-line text-left text-[11.5px] uppercase tracking-[0.06em] text-ink-3">
                  <th className="py-2 font-medium">{table.headers[0]}</th>
                  <th className="py-2 text-right font-medium">{table.headers[1]}</th>
                </tr>
              </thead>
              <tbody>
                {table.rows.map(([a, b]) => (
                  <tr key={a} className="border-b border-line last:border-b-0">
                    <td className="py-1.5 text-ink-2">{a}</td>
                    <td className="py-1.5 text-right text-ink tabular">{b}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </Card>
  );
}
