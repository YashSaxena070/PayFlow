import { useMemo, useState, type KeyboardEvent, type ReactNode } from 'react';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { Check, ChevronLeft, ChevronRight, Copy, Eye, EyeOff } from 'lucide-react';
import { useCopy } from '../../lib/hooks';
import { formatNumber } from '../../lib/format';

// ---- Copy ------------------------------------------------------------------------------------------------------

export function CopyButton({ value, label = 'Copy', className }: { value: string; label?: string; className?: string }) {
  const { copied, copy } = useCopy();
  return (
    <button
      type="button"
      onClick={(e) => {
        e.stopPropagation();
        void copy(value);
      }}
      aria-label={copied ? 'Copied' : label}
      title={copied ? 'Copied' : label}
      className={clsx(
        'relative inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-md text-ink-3 transition-colors hover:bg-surface-3 hover:text-ink',
        className,
      )}
    >
      <AnimatePresence mode="wait" initial={false}>
        {copied ? (
          <motion.span key="ok" initial={{ scale: 0.4, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} exit={{ scale: 0.4, opacity: 0 }} transition={{ duration: 0.15 }}>
            <Check className="h-3.5 w-3.5 text-good-text" />
          </motion.span>
        ) : (
          <motion.span key="copy" initial={{ scale: 0.4, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} exit={{ scale: 0.4, opacity: 0 }} transition={{ duration: 0.15 }}>
            <Copy className="h-3.5 w-3.5" />
          </motion.span>
        )}
      </AnimatePresence>
    </button>
  );
}

/** A read-only value with a copy button; secrets can be masked until revealed. */
export function CopyField({ value, secret = false, className, mono = true }: { value: string; secret?: boolean; className?: string; mono?: boolean }) {
  const [visible, setVisible] = useState(!secret);
  return (
    <div className={clsx('flex min-w-0 items-center gap-1 rounded-lg bg-surface-2 py-1 pl-3 pr-1 ring-1 ring-inset ring-line', className)}>
      <span className={clsx('min-w-0 flex-1 truncate text-[13px] text-ink', mono && 'font-mono text-[12.5px]')}>
        {visible ? value : '•'.repeat(Math.min(32, Math.max(12, value.length)))}
      </span>
      {secret && (
        <button
          type="button"
          onClick={() => setVisible((v) => !v)}
          className="inline-flex h-6 w-6 items-center justify-center rounded-md text-ink-3 hover:bg-surface-3 hover:text-ink"
          aria-label={visible ? 'Hide' : 'Show'}
        >
          {visible ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
        </button>
      )}
      <CopyButton value={value} />
    </div>
  );
}

/** A shortened identifier that copies the full value. */
export function IdChip({ value, length = 8, prefix, className }: { value: string; length?: number; prefix?: string; className?: string }) {
  const { copied, copy } = useCopy();
  return (
    <button
      type="button"
      title={`${value} — click to copy`}
      onClick={(e) => {
        e.stopPropagation();
        void copy(value);
      }}
      className={clsx(
        'inline-flex max-w-full items-center gap-1 rounded-md px-1.5 py-0.5 font-mono text-[12px] text-ink-2 ring-1 ring-inset ring-line transition-colors hover:bg-surface-3 hover:text-ink',
        className,
      )}
    >
      {prefix && <span className="text-ink-3">{prefix}</span>}
      <span className="truncate">{value.replace(/-/g, '').slice(0, length)}</span>
      {copied ? <Check className="h-3 w-3 text-good-text" /> : <Copy className="h-3 w-3 opacity-50" />}
    </button>
  );
}

// ---- Description list --------------------------------------------------------------------------------------------

export function DescriptionList({ items, className, columns = 1 }: { items: { label: ReactNode; value: ReactNode; hidden?: boolean }[]; className?: string; columns?: 1 | 2 }) {
  return (
    <dl className={clsx('grid gap-x-6', columns === 2 ? 'sm:grid-cols-2' : '', className)}>
      {items
        .filter((item) => !item.hidden)
        .map((item, index) => (
          <div key={index} className="flex min-w-0 items-start justify-between gap-4 border-b border-line py-2.5 last:border-b-0 sm:[&:nth-last-child(2)]:border-b-0">
            <dt className="shrink-0 text-[13px] text-ink-3">{item.label}</dt>
            <dd className="min-w-0 text-right text-[13px] text-ink [overflow-wrap:anywhere]">{item.value}</dd>
          </div>
        ))}
    </dl>
  );
}

// ---- Table -------------------------------------------------------------------------------------------------------

export interface Column<T> {
  key: string;
  header: ReactNode;
  cell: (row: T) => ReactNode;
  align?: 'left' | 'right';
  className?: string;
  /** Hide on narrow screens. */
  hideBelow?: 'sm' | 'md' | 'lg' | 'xl';
}

const HIDE: Record<string, string> = {
  sm: 'hidden sm:table-cell',
  md: 'hidden md:table-cell',
  lg: 'hidden lg:table-cell',
  xl: 'hidden xl:table-cell',
};

export function DataTable<T>({
  columns,
  rows,
  rowKey,
  onRowClick,
  dimmed = false,
  className,
}: {
  columns: Column<T>[];
  rows: T[];
  rowKey: (row: T) => string;
  onRowClick?: (row: T) => void;
  /** Keep the previous rows visible while new data loads. */
  dimmed?: boolean;
  className?: string;
}) {
  const onKey = (row: T) => (event: KeyboardEvent<HTMLTableRowElement>) => {
    if (onRowClick && (event.key === 'Enter' || event.key === ' ')) {
      event.preventDefault();
      onRowClick(row);
    }
  };
  return (
    <div className={clsx('overflow-x-auto', className)}>
      <table className={clsx('w-full border-collapse text-left text-[13.5px] transition-opacity duration-200', dimmed && 'opacity-55')}>
        <thead>
          <tr className="border-b border-line">
            {columns.map((col) => (
              <th
                key={col.key}
                scope="col"
                className={clsx(
                  'whitespace-nowrap px-4 py-2.5 text-[11.5px] font-medium uppercase tracking-[0.06em] text-ink-3 first:pl-5 last:pr-5',
                  col.align === 'right' && 'text-right',
                  col.hideBelow && HIDE[col.hideBelow],
                )}
              >
                {col.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <motion.tr
              key={rowKey(row)}
              initial={{ opacity: 0, y: 4 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ duration: 0.25, delay: Math.min(index, 12) * 0.018, ease: [0.16, 1, 0.3, 1] }}
              onClick={onRowClick ? () => onRowClick(row) : undefined}
              onKeyDown={onRowClick ? onKey(row) : undefined}
              tabIndex={onRowClick ? 0 : undefined}
              className={clsx(
                'group border-b border-line last:border-b-0',
                onRowClick && 'cursor-pointer transition-colors hover:bg-surface-2 focus-visible:bg-surface-2 focus-visible:outline-none',
              )}
            >
              {columns.map((col) => (
                <td
                  key={col.key}
                  className={clsx(
                    'px-4 py-3 align-middle first:pl-5 last:pr-5',
                    col.align === 'right' && 'text-right tabular',
                    col.hideBelow && HIDE[col.hideBelow],
                    col.className,
                  )}
                >
                  {col.cell(row)}
                </td>
              ))}
            </motion.tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function Pagination({
  page,
  size,
  totalItems,
  totalPages,
  onPage,
}: {
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  onPage: (page: number) => void;
}) {
  if (totalItems === 0) return null;
  const from = page * size + 1;
  const to = Math.min(totalItems, (page + 1) * size);
  return (
    <div className="flex items-center justify-between gap-4 border-t border-line px-5 py-3 text-[13px] text-ink-3">
      <span className="tabular">
        {formatNumber(from)}–{formatNumber(to)} of {formatNumber(totalItems)}
      </span>
      <div className="flex items-center gap-1">
        <button
          type="button"
          onClick={() => onPage(page - 1)}
          disabled={page <= 0}
          className="inline-flex h-8 items-center gap-1 rounded-lg px-2.5 font-medium text-ink-2 transition-colors hover:bg-surface-3 hover:text-ink disabled:pointer-events-none disabled:opacity-40"
        >
          <ChevronLeft className="h-4 w-4" /> Previous
        </button>
        <button
          type="button"
          onClick={() => onPage(page + 1)}
          disabled={page >= totalPages - 1}
          className="inline-flex h-8 items-center gap-1 rounded-lg px-2.5 font-medium text-ink-2 transition-colors hover:bg-surface-3 hover:text-ink disabled:pointer-events-none disabled:opacity-40"
        >
          Next <ChevronRight className="h-4 w-4" />
        </button>
      </div>
    </div>
  );
}

// ---- JSON & code -------------------------------------------------------------------------------------------------

type Token = { text: string; kind: 'key' | 'string' | 'number' | 'literal' | 'punct' };

const JSON_TOKEN = /("(?:\\.|[^"\\])*")(\s*:)?|\b(true|false|null)\b|(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)/g;

function tokenizeJson(text: string): Token[] {
  const tokens: Token[] = [];
  let last = 0;
  for (const match of text.matchAll(JSON_TOKEN)) {
    const index = match.index ?? 0;
    if (index > last) tokens.push({ text: text.slice(last, index), kind: 'punct' });
    if (match[1]) {
      tokens.push({ text: match[1], kind: match[2] ? 'key' : 'string' });
      if (match[2]) tokens.push({ text: match[2], kind: 'punct' });
    } else if (match[3]) {
      tokens.push({ text: match[3], kind: 'literal' });
    } else if (match[4]) {
      tokens.push({ text: match[4], kind: 'number' });
    }
    last = index + match[0].length;
  }
  if (last < text.length) tokens.push({ text: text.slice(last), kind: 'punct' });
  return tokens;
}

const TOKEN_CLASS: Record<Token['kind'], string> = {
  key: 'text-[#7c3aed] dark:text-[#c4b5fd]',
  string: 'text-[#047857] dark:text-[#6ee7b7]',
  number: 'text-[#b45309] dark:text-[#fcd34d]',
  literal: 'text-[#be185d] dark:text-[#f9a8d4]',
  punct: 'text-ink-3',
};

function toPrettyJson(value: unknown): string {
  if (typeof value === 'string') {
    try {
      return JSON.stringify(JSON.parse(value), null, 2);
    } catch {
      return value;
    }
  }
  if (value === undefined) return '';
  return JSON.stringify(value, null, 2);
}

/** Pretty JSON with syntax colours. Payloads come from gateways and merchants, so values only ever render as text. */
export function JsonView({ value, className, maxHeight = 420 }: { value: unknown; className?: string; maxHeight?: number }) {
  const text = useMemo(() => toPrettyJson(value), [value]);
  const tokens = useMemo(() => (text.length > 200_000 ? [{ text, kind: 'punct' as const }] : tokenizeJson(text)), [text]);
  return (
    <div className={clsx('group relative rounded-xl bg-surface-2 ring-1 ring-inset ring-line', className)}>
      <div className="absolute right-2 top-2 opacity-0 transition-opacity group-hover:opacity-100 focus-within:opacity-100">
        <CopyButton value={text} label="Copy JSON" />
      </div>
      <pre className="overflow-auto p-4 font-mono text-[12px] leading-[1.65]" style={{ maxHeight }}>
        <code>
          {tokens.map((token, i) => (
            <span key={i} className={TOKEN_CLASS[token.kind]}>
              {token.text}
            </span>
          ))}
        </code>
      </pre>
    </div>
  );
}

const CODE_TOKEN = /(#[^\n]*|\/\/[^\n]*)|('(?:\\.|[^'\\])*'|"(?:\\.|[^"\\])*"|`(?:\\.|[^`\\])*`)|(\s--?[a-zA-Z][\w-]*)|\b(const|let|await|async|import|from|return|function|if|else|new|true|false|null|curl|def|for|in)\b/g;

function tokenizeCode(code: string) {
  const out: { text: string; cls: string }[] = [];
  let last = 0;
  for (const m of code.matchAll(CODE_TOKEN)) {
    const index = m.index ?? 0;
    if (index > last) out.push({ text: code.slice(last, index), cls: '' });
    const cls = m[1]
      ? 'text-ink-3 italic'
      : m[2]
        ? 'text-[#047857] dark:text-[#6ee7b7]'
        : m[3]
          ? 'text-[#b45309] dark:text-[#fcd34d]'
          : 'text-[#7c3aed] dark:text-[#c4b5fd]';
    out.push({ text: m[0], cls });
    last = index + m[0].length;
  }
  if (last < code.length) out.push({ text: code.slice(last), cls: '' });
  return out;
}

export function CodeBlock({ code, className, title }: { code: string; className?: string; title?: ReactNode }) {
  const tokens = useMemo(() => tokenizeCode(code), [code]);
  return (
    <div className={clsx('group relative overflow-hidden rounded-xl bg-surface-2 ring-1 ring-inset ring-line', className)}>
      {title && <div className="border-b border-line px-4 py-2 text-[12px] font-medium text-ink-3">{title}</div>}
      <div className="absolute right-2 top-2 z-10">
        <CopyButton value={code} label="Copy code" />
      </div>
      <pre className="overflow-auto p-4 pr-10 font-mono text-[12.5px] leading-[1.7] text-ink">
        <code>
          {tokens.map((t, i) => (
            <span key={i} className={t.cls}>
              {t.text}
            </span>
          ))}
        </code>
      </pre>
    </div>
  );
}
