import type { ReactNode } from 'react';
import { NavLink } from 'react-router-dom';
import clsx from 'clsx';
import { motion } from 'framer-motion';

export interface TabItem {
  to: string;
  label: ReactNode;
  end?: boolean;
  count?: number;
}

/**
 * Route-backed tabs with an underline that slides to the active tab. The bottom rule is an inset shadow, so the
 * underline can sit on it inside the horizontally scrolling bar without overflowing it.
 */
export function RouteTabs({ items, layoutId, className }: { items: TabItem[]; layoutId: string; className?: string }) {
  return (
    <nav className={clsx('flex gap-1 overflow-x-auto shadow-[inset_0_-1px_0_rgb(var(--line))]', className)} aria-label="Sections">
      {items.map((item) => (
        <NavLink
          key={item.to}
          to={item.to}
          end={item.end}
          className={({ isActive }) =>
            clsx(
              'relative whitespace-nowrap px-3 pb-3 pt-1 text-[13.5px] font-medium transition-colors',
              isActive ? 'text-ink' : 'text-ink-3 hover:text-ink-2',
            )
          }
        >
          {({ isActive }) => (
            <>
              <span className="inline-flex items-center gap-1.5">
                {item.label}
                {item.count !== undefined && item.count > 0 && (
                  <span className="rounded-full bg-surface-3 px-1.5 text-[11px] tabular text-ink-2">{item.count}</span>
                )}
              </span>
              {isActive && (
                <motion.span
                  layoutId={layoutId}
                  className="absolute inset-x-2 bottom-0 h-[2px] rounded-full bg-accent"
                  transition={{ type: 'spring', stiffness: 500, damping: 40 }}
                />
              )}
            </>
          )}
        </NavLink>
      ))}
    </nav>
  );
}

/** State-backed tabs (not tied to the URL). */
export function Tabs<T extends string>({
  value,
  onChange,
  items,
  layoutId,
  className,
}: {
  value: T;
  onChange: (value: T) => void;
  items: { value: T; label: ReactNode; count?: number }[];
  layoutId: string;
  className?: string;
}) {
  return (
    <div className={clsx('flex gap-1 overflow-x-auto shadow-[inset_0_-1px_0_rgb(var(--line))]', className)} role="tablist">
      {items.map((item) => {
        const active = item.value === value;
        return (
          <button
            key={item.value}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange(item.value)}
            className={clsx('relative whitespace-nowrap px-3 pb-3 pt-1 text-[13.5px] font-medium transition-colors', active ? 'text-ink' : 'text-ink-3 hover:text-ink-2')}
          >
            <span className="inline-flex items-center gap-1.5">
              {item.label}
              {item.count !== undefined && item.count > 0 && <span className="rounded-full bg-surface-3 px-1.5 text-[11px] tabular text-ink-2">{item.count}</span>}
            </span>
            {active && (
              <motion.span layoutId={layoutId} className="absolute inset-x-2 bottom-0 h-[2px] rounded-full bg-accent" transition={{ type: 'spring', stiffness: 500, damping: 40 }} />
            )}
          </button>
        );
      })}
    </div>
  );
}
