import { useId, useLayoutEffect, useRef } from 'react';
import clsx from 'clsx';
import { animate, useReducedMotion } from 'framer-motion';
import { connectorBrand } from '../../lib/meta';

export function LogoMark({ className, animated = false }: { className?: string; animated?: boolean }) {
  const id = useId().replace(/:/g, '');
  return (
    <svg viewBox="0 0 32 32" className={clsx('shrink-0', className ?? 'h-7 w-7')} aria-hidden="true">
      <defs>
        <linearGradient id={`lg-${id}`} x1="0" y1="0" x2="32" y2="32" gradientUnits="userSpaceOnUse">
          <stop offset="0" stopColor="#8b7dff" />
          <stop offset="1" stopColor="#4a3ae0" />
        </linearGradient>
      </defs>
      <rect width="32" height="32" rx="8" fill={`url(#lg-${id})`} />
      <path
        d="M8.5 16h4.5c3.2 0 4.3-6 8-6h2.5M13 16c3.2 0 4.3 6 8 6h2.5M13 16h10.5"
        fill="none"
        stroke="#fff"
        strokeWidth="2.4"
        strokeLinecap="round"
        className={animated ? 'animate-dash-flow' : undefined}
        strokeDasharray={animated ? '20 4' : undefined}
      />
      <circle cx="8.5" cy="16" r="2.3" fill="#fff" />
    </svg>
  );
}

export function Logo({ className, compact = false }: { className?: string; compact?: boolean }) {
  return (
    <span className={clsx('inline-flex items-center gap-2', className)}>
      <LogoMark />
      {!compact && <span className="text-[16px] font-semibold tracking-[-0.02em] text-ink">FluxPay</span>}
    </span>
  );
}

export function ConnectorMark({ code, size = 'md', className }: { code: string | null | undefined; size?: 'xs' | 'sm' | 'md' | 'lg'; className?: string }) {
  const brand = connectorBrand(code);
  const sizes = { xs: 'h-5 w-5 text-[10px] rounded-[5px]', sm: 'h-6 w-6 text-[11px] rounded-md', md: 'h-8 w-8 text-[13px] rounded-lg', lg: 'h-11 w-11 text-[17px] rounded-xl' };
  return (
    <span
      className={clsx('inline-flex shrink-0 items-center justify-center font-bold shadow-[inset_0_0_0_1px_rgb(255_255_255/0.12)]', sizes[size], className)}
      style={{ backgroundColor: brand.bg, color: brand.fg }}
      aria-hidden="true"
    >
      {brand.glyph}
    </span>
  );
}

export function ConnectorName({ code, size = 'sm', className }: { code: string | null | undefined; size?: 'xs' | 'sm'; className?: string }) {
  if (!code) return <span className="text-ink-3">—</span>;
  return (
    <span className={clsx('inline-flex items-center gap-2', className)}>
      <ConnectorMark code={code} size={size === 'xs' ? 'xs' : 'sm'} />
      <span className="truncate">{connectorBrand(code).name}</span>
    </span>
  );
}

/** Counts up (or down) to a new value. Text is written directly so re-renders don't interrupt the motion. */
export function NumberTicker({ value, format, className, duration = 0.9 }: { value: number; format: (value: number) => string; className?: string; duration?: number }) {
  const ref = useRef<HTMLSpanElement>(null);
  /** The value currently on screen, so a new target continues from wherever the last animation got to. */
  const displayed = useRef(0);
  const formatRef = useRef(format);
  formatRef.current = format;
  const reduce = useReducedMotion();

  useLayoutEffect(() => {
    const node = ref.current;
    if (!node) return;
    const from = displayed.current;
    if (reduce || from === value) {
      displayed.current = value;
      node.textContent = formatRef.current(value);
      return;
    }
    node.textContent = formatRef.current(from);
    const controls = animate(from, value, {
      duration,
      ease: [0.16, 1, 0.3, 1],
      onUpdate: (latest) => {
        displayed.current = latest;
        node.textContent = formatRef.current(latest);
      },
    });
    return () => controls.stop();
  }, [value, duration, reduce]);

  // Keep the text right when only the formatter changes (for example a new currency).
  useLayoutEffect(() => {
    if (ref.current && displayed.current === value) ref.current.textContent = format(value);
  }, [format, value]);

  return <span ref={ref} className={className} />;
}
