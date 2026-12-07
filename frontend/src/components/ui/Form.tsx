import { forwardRef, useId, useState, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes, type TextareaHTMLAttributes } from 'react';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { Check, ChevronDown, Plus, X } from 'lucide-react';
import { currencySymbol } from '../../lib/format';

export function Field({
  label,
  hint,
  error,
  children,
  className,
  htmlFor,
  optional,
}: {
  label?: ReactNode;
  hint?: ReactNode;
  error?: ReactNode;
  children: ReactNode;
  className?: string;
  htmlFor?: string;
  optional?: boolean;
}) {
  return (
    <div className={className}>
      {label && (
        <label htmlFor={htmlFor} className="label">
          {label}
          {optional && <span className="ml-1.5 font-normal text-ink-3">Optional</span>}
        </label>
      )}
      {children}
      {error ? (
        <p className="mt-1.5 text-[12.5px] text-bad-text" role="alert">
          {error}
        </p>
      ) : (
        hint && <p className="mt-1.5 text-[12.5px] leading-relaxed text-ink-3">{hint}</p>
      )}
    </div>
  );
}

export const Input = forwardRef<HTMLInputElement, InputHTMLAttributes<HTMLInputElement> & { leading?: ReactNode; trailing?: ReactNode; invalid?: boolean }>(
  function Input({ className, leading, trailing, invalid, ...rest }, ref) {
    if (!leading && !trailing) {
      return <input ref={ref} className={clsx('input-base h-9', invalid && '!border-bad focus:!ring-bad/15', className)} aria-invalid={invalid || undefined} {...rest} />;
    }
    return (
      <div className="relative">
        {leading && <span className="pointer-events-none absolute inset-y-0 left-3 flex items-center text-ink-3 [&>svg]:h-4 [&>svg]:w-4">{leading}</span>}
        <input
          ref={ref}
          className={clsx('input-base h-9', leading && 'pl-9', trailing && 'pr-10', invalid && '!border-bad', className)}
          aria-invalid={invalid || undefined}
          {...rest}
        />
        {trailing && <span className="absolute inset-y-0 right-2 flex items-center text-ink-3">{trailing}</span>}
      </div>
    );
  },
);

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaHTMLAttributes<HTMLTextAreaElement>>(function Textarea({ className, rows = 3, ...rest }, ref) {
  return <textarea ref={ref} rows={rows} className={clsx('input-base resize-y leading-relaxed', className)} {...rest} />;
});

export const Select = forwardRef<HTMLSelectElement, SelectHTMLAttributes<HTMLSelectElement>>(function Select({ className, children, ...rest }, ref) {
  return (
    <div className={clsx('relative', className)}>
      <select ref={ref} className="input-base h-9 cursor-pointer appearance-none pr-9" {...rest}>
        {children}
      </select>
      <ChevronDown className="pointer-events-none absolute right-3 top-1/2 h-4 w-4 -translate-y-1/2 text-ink-3" />
    </div>
  );
});

export function Checkbox({
  checked,
  onChange,
  label,
  description,
  disabled,
  className,
}: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: ReactNode;
  description?: ReactNode;
  disabled?: boolean;
  className?: string;
}) {
  const id = useId();
  return (
    <label htmlFor={id} className={clsx('flex cursor-pointer items-start gap-3', disabled && 'cursor-not-allowed opacity-60', className)}>
      <span className="relative mt-[2px] flex h-4 w-4 shrink-0">
        <input id={id} type="checkbox" className="peer sr-only" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)} />
        <span
          className={clsx(
            'flex h-4 w-4 items-center justify-center rounded-[5px] ring-1 ring-inset transition-colors peer-focus-visible:ring-2 peer-focus-visible:ring-accent',
            checked ? 'bg-accent ring-accent' : 'bg-surface ring-line-strong',
          )}
        >
          <motion.span initial={false} animate={{ scale: checked ? 1 : 0, opacity: checked ? 1 : 0 }} transition={{ type: 'spring', stiffness: 600, damping: 30 }}>
            <Check className="h-3 w-3 text-white" strokeWidth={3} />
          </motion.span>
        </span>
      </span>
      <span className="min-w-0">
        <span className="block text-[13.5px] font-medium text-ink">{label}</span>
        {description && <span className="mt-0.5 block text-[12.5px] leading-relaxed text-ink-3">{description}</span>}
      </span>
    </label>
  );
}

export function Switch({
  checked,
  onChange,
  label,
  disabled,
  size = 'md',
}: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: string;
  disabled?: boolean;
  size?: 'sm' | 'md';
}) {
  const sm = size === 'sm';
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={(e) => {
        e.stopPropagation();
        onChange(!checked);
      }}
      className={clsx(
        'relative inline-flex shrink-0 items-center rounded-full p-[2px] transition-colors duration-200 disabled:cursor-not-allowed disabled:opacity-50',
        sm ? 'h-[18px] w-8' : 'h-[22px] w-10',
        checked ? 'bg-accent' : 'bg-line-strong',
      )}
    >
      <motion.span
        layout
        transition={{ type: 'spring', stiffness: 700, damping: 35 }}
        className={clsx('block rounded-full bg-white shadow-[0_1px_3px_rgb(0_0_0/0.25)]', sm ? 'h-[14px] w-[14px]' : 'h-[18px] w-[18px]', checked && 'ml-auto')}
      />
    </button>
  );
}

export function SegmentedControl<T extends string>({
  value,
  onChange,
  options,
  size = 'md',
  layoutId,
  className,
}: {
  value: T;
  onChange: (value: T) => void;
  options: { value: T; label: ReactNode }[];
  size?: 'sm' | 'md';
  /** Unique per control on the page so the sliding highlight animates within it. */
  layoutId: string;
  className?: string;
}) {
  return (
    <div role="radiogroup" className={clsx('inline-flex items-center rounded-lg bg-surface-3 p-[3px]', className)}>
      {options.map((option) => {
        const active = option.value === value;
        return (
          <button
            key={option.value}
            type="button"
            role="radio"
            aria-checked={active}
            onClick={() => onChange(option.value)}
            className={clsx(
              'relative rounded-md font-medium transition-colors',
              size === 'sm' ? 'h-7 px-2.5 text-[12.5px]' : 'h-8 px-3 text-[13px]',
              active ? 'text-ink' : 'text-ink-3 hover:text-ink-2',
            )}
          >
            {active && (
              <motion.span
                layoutId={layoutId}
                className="absolute inset-0 rounded-md bg-surface shadow-[0_1px_2px_rgb(0_0_0/0.08),0_0_0_1px_rgb(var(--line))]"
                transition={{ type: 'spring', stiffness: 500, damping: 38 }}
              />
            )}
            <span className="relative z-10">{option.label}</span>
          </button>
        );
      })}
    </div>
  );
}

/** Amount entry in major units ("1,299.50"); the caller converts to minor units. */
export const MoneyInput = forwardRef<HTMLInputElement, InputHTMLAttributes<HTMLInputElement> & { currency: string; invalid?: boolean }>(function MoneyInput(
  { currency, className, invalid, ...rest },
  ref,
) {
  const symbol = currencySymbol(currency);
  return (
    <div className="relative">
      <span className="pointer-events-none absolute inset-y-0 left-3 flex items-center text-[14px] text-ink-3">{symbol}</span>
      <input
        ref={ref}
        inputMode="decimal"
        autoComplete="off"
        className={clsx('input-base h-9 tabular', symbol.length > 1 ? 'pl-11' : 'pl-7', invalid && '!border-bad', className)}
        aria-invalid={invalid || undefined}
        {...rest}
      />
    </div>
  );
});

/** Multi-select rendered as toggleable chips. */
export function ChipSelect({
  options,
  value,
  onChange,
  format = (v) => v,
}: {
  options: string[];
  value: string[];
  onChange: (value: string[]) => void;
  format?: (value: string) => ReactNode;
}) {
  return (
    <div className="flex flex-wrap gap-1.5">
      {options.map((option) => {
        const active = value.includes(option);
        return (
          <button
            key={option}
            type="button"
            aria-pressed={active}
            onClick={() => onChange(active ? value.filter((v) => v !== option) : [...value, option])}
            className={clsx(
              'inline-flex h-7 items-center gap-1 rounded-full px-2.5 text-[12.5px] font-medium ring-1 ring-inset transition-all duration-150',
              active ? 'bg-accent/10 text-accent-text ring-accent/40' : 'bg-surface text-ink-2 ring-line hover:ring-line-strong',
            )}
          >
            {active && <Check className="h-3 w-3" strokeWidth={3} />}
            {format(option)}
          </button>
        );
      })}
    </div>
  );
}

/** Editable list of string pairs, for payment metadata and routing conditions. */
export function KeyValueEditor({
  value,
  onChange,
  keyPlaceholder = 'key',
  valuePlaceholder = 'value',
  max = 20,
}: {
  value: [string, string][];
  onChange: (value: [string, string][]) => void;
  keyPlaceholder?: string;
  valuePlaceholder?: string;
  max?: number;
}) {
  const update = (index: number, pair: [string, string]) => onChange(value.map((p, i) => (i === index ? pair : p)));
  return (
    <div className="space-y-2">
      {value.map(([k, v], index) => (
        <motion.div key={index} initial={{ opacity: 0, height: 0 }} animate={{ opacity: 1, height: 'auto' }} className="flex items-center gap-2">
          <input className="input-base h-9 font-mono text-[12.5px]" placeholder={keyPlaceholder} value={k} onChange={(e) => update(index, [e.target.value, v])} aria-label="Key" />
          <input className="input-base h-9 font-mono text-[12.5px]" placeholder={valuePlaceholder} value={v} onChange={(e) => update(index, [k, e.target.value])} aria-label="Value" />
          <button
            type="button"
            onClick={() => onChange(value.filter((_, i) => i !== index))}
            className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-lg text-ink-3 hover:bg-surface-3 hover:text-ink"
            aria-label="Remove"
          >
            <X className="h-4 w-4" />
          </button>
        </motion.div>
      ))}
      {value.length < max && (
        <button type="button" onClick={() => onChange([...value, ['', '']])} className="inline-flex items-center gap-1.5 text-[13px] font-medium text-accent-text hover:underline">
          <Plus className="h-3.5 w-3.5" /> Add {value.length === 0 ? 'a field' : 'another'}
        </button>
      )}
    </div>
  );
}

export function pairsToRecord(pairs: [string, string][]): Record<string, string> | undefined {
  const entries = pairs.map(([k, v]) => [k.trim(), v.trim()] as const).filter(([k]) => k.length > 0);
  return entries.length ? Object.fromEntries(entries) : undefined;
}

export function useFieldErrors() {
  const [errors, setErrors] = useState<Record<string, string>>({});
  return {
    errors,
    set: setErrors,
    clear: (key: string) => setErrors((current) => (key in current ? Object.fromEntries(Object.entries(current).filter(([k]) => k !== key)) : current)),
  };
}
