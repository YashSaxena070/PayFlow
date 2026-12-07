import { useId } from 'react';
import clsx from 'clsx';
import { motion, useReducedMotion } from 'framer-motion';
import { linear, monotonePath, useWidth } from './scale';

/** A tiny trend line for stat tiles: no axes, slot-1 hue, soft area. */
export function Sparkline({ values, height = 36, className }: { values: number[]; height?: number; className?: string }) {
  const { ref, width } = useWidth<HTMLDivElement>();
  const reduce = useReducedMotion();
  const id = useId().replace(/:/g, '');
  const max = Math.max(...values, 0);
  const min = Math.min(...values, 0);
  const pad = 3;
  const x = linear([0, Math.max(1, values.length - 1)], [pad, Math.max(pad, width - pad)]);
  const y = linear([min, max === min ? min + 1 : max], [height - pad, pad]);
  const coords = values.map((v, i) => [x(i), y(v)] as [number, number]);
  const line = monotonePath(coords);
  const area = coords.length > 1 ? `${line}L${coords[coords.length - 1][0]},${height}L${coords[0][0]},${height}Z` : '';
  const last = coords[coords.length - 1];

  return (
    <div ref={ref} className={clsx('w-full', className)} style={{ height }} aria-hidden="true">
      {width > 0 && values.length > 1 && (
        <svg width={width} height={height} className="overflow-visible">
          <defs>
            <linearGradient id={`spark-${id}`} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="rgb(var(--chart-1))" stopOpacity="0.18" />
              <stop offset="100%" stopColor="rgb(var(--chart-1))" stopOpacity="0" />
            </linearGradient>
          </defs>
          <motion.path d={area} fill={`url(#spark-${id})`} initial={reduce ? false : { opacity: 0 }} animate={{ opacity: 1 }} transition={{ duration: 0.6, delay: 0.3 }} />
          <motion.path
            d={line}
            fill="none"
            stroke="rgb(var(--chart-1))"
            strokeWidth={1.75}
            strokeLinecap="round"
            strokeLinejoin="round"
            initial={reduce ? false : { pathLength: 0 }}
            animate={{ pathLength: 1 }}
            transition={{ duration: 1, ease: [0.16, 1, 0.3, 1] }}
          />
          {last && <circle cx={last[0]} cy={last[1]} r={3} fill="rgb(var(--chart-1))" stroke="rgb(var(--surface))" strokeWidth={1.5} />}
        </svg>
      )}
    </div>
  );
}

/** A ratio against a whole: same-hue track and fill, 4px rounded ends. */
export function Meter({ ratio, className, label }: { ratio: number | null | undefined; className?: string; label?: string }) {
  const reduce = useReducedMotion();
  const value = Math.max(0, Math.min(1, ratio ?? 0));
  return (
    <div
      className={clsx('relative h-1.5 w-full overflow-hidden rounded-[4px] bg-chart-1/15', className)}
      role="meter"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={ratio === null || ratio === undefined ? undefined : Math.round(value * 100)}
      aria-label={label}
    >
      <motion.div
        className="absolute inset-y-0 left-0 rounded-[4px] bg-chart-1"
        initial={reduce ? false : { width: 0 }}
        animate={{ width: `${value * 100}%` }}
        transition={{ duration: 0.8, ease: [0.16, 1, 0.3, 1] }}
      />
    </div>
  );
}

export interface RankedRow {
  key: string;
  label: string;
  value: number;
  display: string;
  secondary?: string;
}

/** Ranked horizontal bars on one baseline: one hue, largest first, values printed at the end. */
export function RankedBars({ rows, max, className }: { rows: RankedRow[]; max?: number; className?: string }) {
  const reduce = useReducedMotion();
  const top = max ?? Math.max(1, ...rows.map((r) => r.value));
  return (
    <ul className={clsx('space-y-3', className)}>
      {rows.map((row, index) => (
        <li key={row.key} className="group" title={row.secondary ? `${row.label}: ${row.display} · ${row.secondary}` : `${row.label}: ${row.display}`}>
          <div className="mb-1.5 flex items-baseline justify-between gap-3 text-[13px]">
            <span className="min-w-0 truncate text-ink-2 group-hover:text-ink">{row.label}</span>
            <span className="shrink-0 tabular">
              <span className="font-medium text-ink">{row.display}</span>
              {row.secondary && <span className="ml-1.5 text-ink-3">{row.secondary}</span>}
            </span>
          </div>
          <div className="h-2 w-full">
            <motion.div
              className="h-2 rounded-r-[4px] bg-chart-1 transition-[filter] group-hover:brightness-110"
              style={{ width: `${Math.max(1.5, (row.value / top) * 100)}%`, transformOrigin: 'left' }}
              initial={reduce ? false : { scaleX: 0 }}
              animate={{ scaleX: 1 }}
              transition={{ duration: 0.7, delay: index * 0.05, ease: [0.16, 1, 0.3, 1] }}
            />
          </div>
        </li>
      ))}
    </ul>
  );
}
