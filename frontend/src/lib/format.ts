// Formatting for money (minor units), numbers, dates and identifiers.

const fractionDigitsCache = new Map<string, number>();

/** Decimal places the currency uses (2 for USD/INR, 0 for JPY, 3 for KWD). */
export function currencyDigits(currency: string): number {
  const code = currency.toUpperCase();
  const cached = fractionDigitsCache.get(code);
  if (cached !== undefined) return cached;
  let digits = 2;
  try {
    digits = new Intl.NumberFormat('en', { style: 'currency', currency: code }).resolvedOptions().maximumFractionDigits ?? 2;
  } catch {
    digits = 2;
  }
  fractionDigitsCache.set(code, digits);
  return digits;
}

export function toMajor(minor: number, currency: string): number {
  return minor / 10 ** currencyDigits(currency);
}

/** Parses a major-unit string ("1,299.50") into minor units, or null when it is not a valid amount. */
export function toMinor(major: string, currency: string): number | null {
  const cleaned = major.replace(/[\s,_]/g, '');
  if (!/^\d+(\.\d+)?$/.test(cleaned)) return null;
  const digits = currencyDigits(currency);
  const [whole, fraction = ''] = cleaned.split('.');
  if (fraction.length > digits) return null;
  const value = Number(whole) * 10 ** digits + Number(fraction.padEnd(digits, '0') || '0');
  return Number.isSafeInteger(value) ? value : null;
}

export function formatMoney(minor: number | null | undefined, currency: string | null | undefined, options: { compact?: boolean; sign?: boolean } = {}): string {
  if (minor === null || minor === undefined || !currency) return '—';
  const code = currency.toUpperCase();
  const value = toMajor(minor, code);
  try {
    return new Intl.NumberFormat(undefined, {
      style: 'currency',
      currency: code,
      notation: options.compact ? 'compact' : 'standard',
      maximumFractionDigits: options.compact ? (Math.abs(value) >= 1000 ? 1 : currencyDigits(code)) : currencyDigits(code),
      signDisplay: options.sign ? 'exceptZero' : 'auto',
    }).format(value);
  } catch {
    return `${code} ${value.toFixed(currencyDigits(code))}`;
  }
}

/** Amount without the currency symbol, for inputs ("1299.50"). */
export function formatMajorPlain(minor: number, currency: string): string {
  return toMajor(minor, currency).toFixed(currencyDigits(currency));
}

export function currencySymbol(currency: string): string {
  try {
    const parts = new Intl.NumberFormat(undefined, { style: 'currency', currency, currencyDisplay: 'narrowSymbol' }).formatToParts(0);
    return parts.find((p) => p.type === 'currency')?.value ?? currency;
  } catch {
    return currency;
  }
}

export function formatNumber(value: number | null | undefined, options: { compact?: boolean } = {}): string {
  if (value === null || value === undefined) return '—';
  return new Intl.NumberFormat(undefined, {
    notation: options.compact ? 'compact' : 'standard',
    maximumFractionDigits: options.compact ? 1 : 0,
  }).format(value);
}

/** Formats a 0..1 ratio as a percentage. */
export function formatPercent(ratio: number | null | undefined, digits = 1): string {
  if (ratio === null || ratio === undefined || Number.isNaN(ratio)) return '—';
  return new Intl.NumberFormat(undefined, { style: 'percent', maximumFractionDigits: digits, minimumFractionDigits: 0 }).format(ratio);
}

export function formatDuration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return '—';
  if (ms < 1000) return `${Math.round(ms)} ms`;
  if (ms < 60_000) return `${(ms / 1000).toFixed(ms < 10_000 ? 2 : 1)} s`;
  return `${Math.round(ms / 60_000)} min`;
}

const dateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const dateTimeSeconds = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'medium' });
const dateOnly = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' });
const timeOnly = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' });

export function formatDateTime(value: string | null | undefined, withSeconds = false): string {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '—' : (withSeconds ? dateTimeSeconds : dateTime).format(date);
}

export function formatDate(value: string | null | undefined): string {
  if (!value) return '—';
  return dateOnly.format(new Date(value));
}

export function formatTime(value: string | null | undefined): string {
  if (!value) return '—';
  return timeOnly.format(new Date(value));
}

const relative = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });

export function formatRelative(value: string | null | undefined, now: number = Date.now()): string {
  if (!value) return '—';
  const diff = new Date(value).getTime() - now;
  const abs = Math.abs(diff);
  if (abs < 45_000) return diff <= 0 ? 'just now' : 'in a few seconds';
  if (abs < 3_600_000) return relative.format(Math.round(diff / 60_000), 'minute');
  if (abs < 86_400_000) return relative.format(Math.round(diff / 3_600_000), 'hour');
  if (abs < 7 * 86_400_000) return relative.format(Math.round(diff / 86_400_000), 'day');
  return formatDate(value);
}

export function shortId(id: string | null | undefined, length = 8): string {
  if (!id) return '—';
  return id.replace(/-/g, '').slice(0, length);
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export function isUuid(value: string): boolean {
  return UUID_RE.test(value.trim());
}

/** "REQUIRES_ACTION" → "Requires action" */
export function humanize(value: string | null | undefined): string {
  if (!value) return '—';
  const words = value.replace(/[_.]+/g, ' ').trim().toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

const METHOD_LABELS: Record<string, string> = {
  CARD: 'Card',
  UPI: 'UPI',
  NETBANKING: 'Net banking',
  WALLET: 'Wallet',
  EMI: 'EMI',
  PAYLATER: 'Pay later',
  BANK_TRANSFER: 'Bank transfer',
  unspecified: 'Customer’s choice',
};

export function methodLabel(method: string | null | undefined): string {
  if (!method) return 'Customer’s choice';
  return METHOD_LABELS[method] ?? humanize(method);
}

export function initials(name: string | null | undefined): string {
  if (!name) return '?';
  const parts = name.trim().split(/\s+/).filter(Boolean);
  return ((parts[0]?.[0] ?? '') + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase() || '?';
}

export function pluralize(count: number, singular: string, plural = `${singular}s`): string {
  return `${formatNumber(count)} ${count === 1 ? singular : plural}`;
}
