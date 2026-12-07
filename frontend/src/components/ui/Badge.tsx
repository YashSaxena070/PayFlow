import type { ReactNode } from 'react';
import clsx from 'clsx';
import { statusMeta, type Tone } from '../../lib/meta';

const TONES: Record<Tone, string> = {
  neutral: 'bg-surface-3 text-ink-2 ring-line-strong/60',
  good: 'bg-good/10 text-good-text ring-good/25',
  warn: 'bg-warn/[0.14] text-warn-text ring-warn/30',
  bad: 'bg-bad/10 text-bad-text ring-bad/25',
  info: 'bg-info/10 text-info-text ring-info/25',
  accent: 'bg-accent/10 text-accent-text ring-accent/25',
};

const DOTS: Record<Tone, string> = {
  neutral: 'bg-ink-3',
  good: 'bg-good',
  warn: 'bg-warn',
  bad: 'bg-bad',
  info: 'bg-info',
  accent: 'bg-accent',
};

export function Badge({ tone = 'neutral', children, className, icon }: { tone?: Tone; children: ReactNode; className?: string; icon?: ReactNode }) {
  return (
    <span
      className={clsx(
        'inline-flex h-[22px] max-w-full items-center gap-1 whitespace-nowrap rounded-full px-2 text-[12px] font-medium ring-1 ring-inset [&>svg]:h-3 [&>svg]:w-3',
        TONES[tone],
        className,
      )}
    >
      {icon}
      {children}
    </span>
  );
}

/** A status pill: colour plus icon plus label, so the state never relies on colour alone. */
export function StatusBadge({ status, label, className }: { status: string | null | undefined; label?: string; className?: string }) {
  const meta = statusMeta(status);
  const Icon = meta.icon;
  return (
    <Badge tone={meta.tone} className={className}>
      {meta.live ? <LiveDot tone={meta.tone} /> : <Icon aria-hidden="true" />}
      {label ?? meta.label}
    </Badge>
  );
}

export function LiveDot({ tone = 'info', className }: { tone?: Tone; className?: string }) {
  return (
    <span className={clsx('relative flex h-2 w-2 shrink-0', className)} aria-hidden="true">
      <span className={clsx('absolute inset-0 rounded-full animate-pulse-ring', DOTS[tone])} />
      <span className={clsx('relative h-2 w-2 rounded-full', DOTS[tone])} />
    </span>
  );
}

export function Dot({ tone = 'neutral', className }: { tone?: Tone; className?: string }) {
  return <span className={clsx('inline-block h-1.5 w-1.5 shrink-0 rounded-full', DOTS[tone], className)} aria-hidden="true" />;
}

export function ModeBadge({ mode }: { mode: string | null | undefined }) {
  if (!mode) return null;
  const live = mode.toUpperCase() === 'LIVE';
  return (
    <Badge tone={live ? 'good' : 'warn'} className="!h-5 !px-1.5 !text-[11px] uppercase tracking-wide">
      {live ? 'Live' : 'Test'}
    </Badge>
  );
}

export function Kbd({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <kbd
      className={clsx(
        'inline-flex h-5 min-w-[20px] items-center justify-center rounded-[5px] bg-surface px-1 font-sans text-[11px] font-medium text-ink-3 shadow-[0_0_0_1px_rgb(var(--line-strong)),0_1px_0_rgb(var(--line-strong))]',
        className,
      )}
    >
      {children}
    </kbd>
  );
}
