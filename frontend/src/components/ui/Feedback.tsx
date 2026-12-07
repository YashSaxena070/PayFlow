import type { ReactNode } from 'react';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { CircleAlert, CircleCheck, Info, RefreshCw, TriangleAlert } from 'lucide-react';
import { isApiError } from '../../lib/api';
import { CopyButton } from './Data';

export function Spinner({ className }: { className?: string }) {
  return (
    <svg className={clsx('animate-spin', className ?? 'h-4 w-4')} viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <circle cx="12" cy="12" r="9" stroke="currentColor" strokeOpacity="0.2" strokeWidth="3" />
      <path d="M21 12a9 9 0 0 0-9-9" stroke="currentColor" strokeWidth="3" strokeLinecap="round" />
    </svg>
  );
}

export function Skeleton({ className }: { className?: string }) {
  return <div className={clsx('skeleton', className ?? 'h-4 w-full')} aria-hidden="true" />;
}

export function SkeletonRows({ rows = 6, columns = 5 }: { rows?: number; columns?: number }) {
  return (
    <div className="divide-y divide-line" aria-busy="true" aria-label="Loading">
      {Array.from({ length: rows }).map((_, r) => (
        <div key={r} className="flex items-center gap-6 px-5 py-4">
          {Array.from({ length: columns }).map((__, c) => (
            <Skeleton key={c} className={clsx('h-3.5', c === 0 ? 'w-28' : c === columns - 1 ? 'ml-auto w-20' : 'w-24')} />
          ))}
        </div>
      ))}
    </div>
  );
}

export function EmptyState({
  icon,
  title,
  description,
  action,
  className,
  compact = false,
}: {
  icon?: ReactNode;
  title: string;
  description?: ReactNode;
  action?: ReactNode;
  className?: string;
  compact?: boolean;
}) {
  return (
    <motion.div
      initial={{ opacity: 0, y: 6 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.3, ease: [0.16, 1, 0.3, 1] }}
      className={clsx('flex flex-col items-center justify-center text-center', compact ? 'px-6 py-10' : 'px-6 py-16', className)}
    >
      {icon && (
        <div className="relative mb-4">
          <div className="absolute inset-0 -m-3 rounded-full bg-accent/10 blur-xl" aria-hidden="true" />
          <div className="relative flex h-12 w-12 items-center justify-center rounded-2xl bg-surface text-accent-text shadow-card [&>svg]:h-5 [&>svg]:w-5">
            {icon}
          </div>
        </div>
      )}
      <h3 className="text-[15px] font-semibold text-ink">{title}</h3>
      {description && <p className="mt-1.5 max-w-sm text-[13.5px] leading-relaxed text-ink-3">{description}</p>}
      {action && <div className="mt-5 flex flex-wrap items-center justify-center gap-2">{action}</div>}
    </motion.div>
  );
}

export function ErrorState({ error, onRetry, className }: { error: unknown; onRetry?: () => void; className?: string }) {
  const message = error instanceof Error ? error.message : 'Something went wrong.';
  const correlationId = isApiError(error) ? error.correlationId : undefined;
  const forbidden = isApiError(error) && error.status === 403;
  return (
    <div className={clsx('flex flex-col items-center px-6 py-14 text-center', className)}>
      <div className="mb-3 flex h-11 w-11 items-center justify-center rounded-2xl bg-bad/10 text-bad-text">
        <TriangleAlert className="h-5 w-5" />
      </div>
      <h3 className="text-[15px] font-semibold">{forbidden ? 'You don’t have access to this' : 'Couldn’t load this'}</h3>
      <p className="mt-1 max-w-md text-[13.5px] text-ink-3">{forbidden ? 'Ask an admin on your team for the permission you need.' : message}</p>
      {correlationId && (
        <div className="mt-3 inline-flex items-center gap-1.5 rounded-md bg-surface-3 px-2 py-1 font-mono text-[11.5px] text-ink-3">
          Request {correlationId}
          <CopyButton value={correlationId} label="Copy request ID" />
        </div>
      )}
      {onRetry && !forbidden && (
        <button onClick={onRetry} className="mt-4 inline-flex items-center gap-1.5 text-[13px] font-medium text-accent-text hover:underline">
          <RefreshCw className="h-3.5 w-3.5" /> Try again
        </button>
      )}
    </div>
  );
}

const CALLOUT_TONES = {
  info: { icon: Info, className: 'bg-info/[0.07] text-info-text ring-info/20' },
  warn: { icon: TriangleAlert, className: 'bg-warn/[0.10] text-warn-text ring-warn/25' },
  bad: { icon: CircleAlert, className: 'bg-bad/[0.07] text-bad-text ring-bad/20' },
  good: { icon: CircleCheck, className: 'bg-good/[0.08] text-good-text ring-good/20' },
};

export function Callout({
  tone = 'info',
  title,
  children,
  className,
  action,
}: {
  tone?: keyof typeof CALLOUT_TONES;
  title?: ReactNode;
  children?: ReactNode;
  className?: string;
  action?: ReactNode;
}) {
  const { icon: Icon, className: toneClass } = CALLOUT_TONES[tone];
  return (
    <div className={clsx('flex gap-3 rounded-xl px-3.5 py-3 text-[13px] ring-1 ring-inset', toneClass, className)} role={tone === 'bad' ? 'alert' : undefined}>
      <Icon className="mt-[1px] h-4 w-4 shrink-0" />
      <div className="min-w-0 flex-1">
        {title && <div className="font-semibold">{title}</div>}
        {children && <div className={clsx('leading-relaxed', title ? 'mt-0.5 opacity-90' : '')}>{children}</div>}
      </div>
      {action && <div className="shrink-0 self-center">{action}</div>}
    </div>
  );
}

/** A friendly message for an error thrown by a mutation. */
export function errorMessage(error: unknown): string {
  if (isApiError(error)) {
    return error.details.length > 0 ? `${error.message} ${error.details.join(' ')}` : error.message;
  }
  return error instanceof Error ? error.message : 'Something went wrong.';
}
