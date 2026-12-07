import { useId, useMemo, useState, type KeyboardEvent, type PointerEvent } from 'react';
import clsx from 'clsx';
import { motion, useReducedMotion } from 'framer-motion';
import { linear, monotonePath, niceTicks, tickIndices, useWidth } from './scale';

export interface SeriesPoint {
  /** Bucket start (epoch ms). */
  t: number;
  /** null leaves a gap (no data for that period), so the line never invents a zero. */
  value: number | null;
}

export interface TooltipRow {
  label: string;
  value: string;
}

/**
 * A single-series time chart (area or line) with a snapping crosshair and tooltip.
 * Follows the dataviz spec: 2px line, ~10% area fill, hairline grid, recessive axis, ≥8px marker with a 2px ring.
 */
export function TimeSeriesChart({
  points,
  formatValue,
  formatTick,
  formatTime,
  label,
  variant = 'area',
  height = 240,
  yMax,
  extraRows,
  dimmed = false,
}: {
  points: SeriesPoint[];
  formatValue: (value: number) => string;
  formatTick: (value: number) => string;
  formatTime: (t: number, mode: 'tick' | 'tooltip') => string;
  /** Series name, shown in the tooltip under the value. */
  label: string;
  variant?: 'area' | 'line';
  height?: number;
  /** Fixed top of the y axis (for ratios); otherwise a nice value above the data. */
  yMax?: number;
  extraRows?: (index: number) => TooltipRow[];
  dimmed?: boolean;
}) {
  const { ref, width } = useWidth<HTMLDivElement>();
  const [active, setActive] = useState<number | null>(null);
  const reduce = useReducedMotion();
  const gradientId = useId().replace(/:/g, '');

  const max = Math.max(0, ...points.map((p) => p.value ?? 0));
  const ticks = useMemo(() => (yMax !== undefined ? niceTicks(yMax, 4) : niceTicks(max, 4)), [max, yMax]);
  const top = ticks[ticks.length - 1];
  const tickLabels = ticks.map(formatTick);
  const longest = Math.max(...tickLabels.map((t) => t.length));

  const margin = { top: 12, right: 14, bottom: 30, left: Math.max(34, longest * 6.6 + 14) };
  const innerWidth = Math.max(0, width - margin.left - margin.right);
  const innerHeight = height - margin.top - margin.bottom;

  const x = linear([0, Math.max(1, points.length - 1)], [0, innerWidth]);
  const y = linear([0, top], [innerHeight, 0]);
  // Consecutive non-null points form one segment; a lone point between gaps is drawn as a marker.
  const segments: [number, number][][] = [];
  let current: [number, number][] = [];
  points.forEach((p, i) => {
    if (p.value === null) {
      if (current.length) segments.push(current);
      current = [];
    } else {
      current.push([x(i), y(p.value)]);
    }
  });
  if (current.length) segments.push(current);
  const line = segments.filter((s) => s.length > 1).map(monotonePath).join('');
  const area = segments
    .filter((s) => s.length > 1)
    .map((s) => `${monotonePath(s)}L${s[s.length - 1][0]},${innerHeight}L${s[0][0]},${innerHeight}Z`)
    .join('');
  const singles = segments.filter((s) => s.length === 1).map((s) => s[0]);
  const xTicks = tickIndices(points.length, Math.max(2, Math.min(7, Math.floor(innerWidth / 90))));

  const pick = (event: PointerEvent<SVGRectElement>) => {
    if (points.length === 0) return;
    const bounds = event.currentTarget.getBoundingClientRect();
    const relative = event.clientX - bounds.left;
    const index = Math.round((relative / Math.max(1, bounds.width)) * (points.length - 1));
    setActive(Math.min(points.length - 1, Math.max(0, index)));
  };

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (points.length === 0) return;
    if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      event.preventDefault();
      const delta = event.key === 'ArrowRight' ? 1 : -1;
      setActive((current) => Math.min(points.length - 1, Math.max(0, (current ?? (delta > 0 ? -1 : points.length)) + delta)));
    } else if (event.key === 'Escape') {
      setActive(null);
    }
  };

  const activePoint = active !== null ? points[active] : null;
  const tooltipLeft = active !== null ? margin.left + x(active) : 0;
  const flip = tooltipLeft > width * 0.62;

  return (
    <div
      ref={ref}
      className={clsx('relative select-none outline-none transition-opacity duration-200', dimmed && 'opacity-50')}
      style={{ height }}
      tabIndex={0}
      role="img"
      aria-label={`${label} chart. Use the left and right arrow keys to read values.`}
      onKeyDown={onKeyDown}
      onBlur={() => setActive(null)}
    >
      {width > 0 && (
        <svg width={width} height={height} className="overflow-visible">
          <defs>
            <linearGradient id={`area-${gradientId}`} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="rgb(var(--chart-1))" stopOpacity="0.16" />
              <stop offset="100%" stopColor="rgb(var(--chart-1))" stopOpacity="0.02" />
            </linearGradient>
          </defs>
          <g transform={`translate(${margin.left},${margin.top})`}>
            {ticks.map((tick, i) => (
              <g key={tick} transform={`translate(0,${y(tick)})`}>
                {i > 0 && <line x1={0} x2={innerWidth} stroke="rgb(var(--chart-grid))" strokeWidth={1} shapeRendering="crispEdges" />}
                <text x={-10} dy="0.32em" textAnchor="end" className="fill-ink-3 text-[11px] tabular">
                  {tickLabels[i]}
                </text>
              </g>
            ))}
            <line x1={0} x2={innerWidth} y1={innerHeight} y2={innerHeight} stroke="rgb(var(--chart-axis))" strokeWidth={1} shapeRendering="crispEdges" />
            {xTicks.map((index) => (
              <text
                key={index}
                x={x(index)}
                y={innerHeight + 19}
                textAnchor={index === 0 ? 'start' : index === points.length - 1 ? 'end' : 'middle'}
                className="fill-ink-3 text-[11px] tabular"
              >
                {formatTime(points[index].t, 'tick')}
              </text>
            ))}

            {variant === 'area' && area && (
              <motion.path
                key={`a-${points.length}`}
                d={area}
                fill={`url(#area-${gradientId})`}
                initial={reduce ? false : { opacity: 0 }}
                animate={{ opacity: 1 }}
                transition={{ duration: 0.6, delay: 0.25 }}
              />
            )}
            {line && (
              <motion.path
                key={`l-${points.length}`}
                d={line}
                fill="none"
                stroke="rgb(var(--chart-1))"
                strokeWidth={2}
                strokeLinejoin="round"
                strokeLinecap="round"
                initial={reduce ? false : { pathLength: 0 }}
                animate={{ pathLength: 1 }}
                transition={{ duration: 0.9, ease: [0.16, 1, 0.3, 1] }}
              />
            )}

            {singles.map(([cx, cy]) => (
              <circle key={`${cx}-${cy}`} cx={cx} cy={cy} r={4} fill="rgb(var(--chart-1))" stroke="rgb(var(--surface))" strokeWidth={2} />
            ))}

            {activePoint && active !== null && (
              <g pointerEvents="none">
                <line x1={x(active)} x2={x(active)} y1={0} y2={innerHeight} stroke="rgb(var(--ink-3))" strokeOpacity={0.45} strokeWidth={1} shapeRendering="crispEdges" />
                {activePoint.value !== null && (
                  <circle cx={x(active)} cy={y(activePoint.value)} r={5} fill="rgb(var(--chart-1))" stroke="rgb(var(--surface))" strokeWidth={2} />
                )}
              </g>
            )}

            <rect
              x={0}
              y={0}
              width={innerWidth}
              height={innerHeight}
              fill="transparent"
              onPointerMove={pick}
              onPointerDown={pick}
              onPointerLeave={() => setActive(null)}
            />
          </g>
        </svg>
      )}

      {activePoint && active !== null && (
        <div
          className="pointer-events-none absolute top-1 z-10 min-w-[160px] rounded-lg bg-surface px-3 py-2.5 shadow-pop"
          style={{ left: tooltipLeft, transform: flip ? 'translateX(calc(-100% - 12px))' : 'translateX(12px)' }}
        >
          <div className="text-[11.5px] text-ink-3">{formatTime(activePoint.t, 'tooltip')}</div>
          <div className="mt-1.5 flex items-center gap-2">
            <span className="h-[2px] w-3 rounded-full bg-chart-1" aria-hidden="true" />
            <span className="text-[14px] font-semibold text-ink">{activePoint.value === null ? 'No data' : formatValue(activePoint.value)}</span>
          </div>
          <div className="ml-5 text-[11.5px] text-ink-3">{label}</div>
          {extraRows && (
            <div className="mt-2 space-y-1 border-t border-line pt-2">
              {extraRows(active).map((row) => (
                <div key={row.label} className="flex items-center justify-between gap-4 text-[12px]">
                  <span className="text-ink-3">{row.label}</span>
                  <span className="font-medium text-ink tabular">{row.value}</span>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
