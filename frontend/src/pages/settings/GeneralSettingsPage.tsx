import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { Check, Lock } from 'lucide-react';
import { api } from '../../lib/api';
import type { Merchant } from '../../lib/types';
import { formatDateTime, formatMoney, initials } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { COUNTRIES, currencyForCountry } from '../../lib/account';
import { isHexColor, readableTextOn, withAlpha } from '../../lib/color';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Field, Input, Select } from '../../components/ui/Form';
import { Badge } from '../../components/ui/Badge';
import { CopyField, DescriptionList } from '../../components/ui/Data';
import { Callout, ErrorState, Skeleton, errorMessage } from '../../components/ui/Feedback';

const SWATCHES = ['#5b4cf0', '#2563eb', '#0891b2', '#059669', '#ca8a04', '#ea580c', '#dc2626', '#db2777', '#111114'];

export default function GeneralSettingsPage() {
  const merchant = useQuery({ queryKey: ['merchant'], queryFn: api.merchant.get });
  if (merchant.isError && !merchant.data) {
    return (
      <Card>
        <ErrorState error={merchant.error} onRetry={() => void merchant.refetch()} />
      </Card>
    );
  }
  if (!merchant.data) {
    return (
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
        <Skeleton className="h-[480px] rounded-xl" />
        <Skeleton className="h-[360px] rounded-xl" />
      </div>
    );
  }
  return <MerchantForm key={merchant.data.updatedAt} merchant={merchant.data} />;
}

function MerchantForm({ merchant }: { merchant: Merchant }) {
  const { can, reload } = useAuth();
  const manage = can(PERMISSIONS.merchantManage);
  const toast = useToast();
  const queryClient = useQueryClient();
  const [form, setForm] = useState({
    name: merchant.name,
    supportEmail: merchant.supportEmail ?? '',
    websiteUrl: merchant.websiteUrl ?? '',
    defaultReturnUrl: merchant.defaultReturnUrl ?? '',
    countryCode: merchant.countryCode ?? '',
    brandColor: merchant.brandColor ?? '',
  });
  const [error, setError] = useState<string | null>(null);

  const original = {
    name: merchant.name,
    supportEmail: merchant.supportEmail ?? '',
    websiteUrl: merchant.websiteUrl ?? '',
    defaultReturnUrl: merchant.defaultReturnUrl ?? '',
    countryCode: merchant.countryCode ?? '',
    brandColor: merchant.brandColor ?? '',
  };
  const changed = (Object.keys(form) as (keyof typeof form)[]).filter((k) => form[k].trim() !== original[k]);
  const urlOk = (v: string) => !v.trim() || /^https?:\/\/\S+\.\S+/i.test(v.trim());
  const errors = {
    name: !form.name.trim() ? 'Enter your business name.' : undefined,
    supportEmail: form.supportEmail.trim() && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.supportEmail.trim()) ? 'Enter a valid email.' : undefined,
    websiteUrl: urlOk(form.websiteUrl) ? undefined : 'Enter a full URL starting with https://',
    defaultReturnUrl: urlOk(form.defaultReturnUrl) ? undefined : 'Enter a full URL starting with https://',
    brandColor: form.brandColor.trim() && !isHexColor(form.brandColor.trim()) ? 'Use a hex colour like #5B4CF0.' : undefined,
  };
  const valid = Object.values(errors).every((e) => !e);

  const save = useMutation({
    mutationFn: () => api.merchant.update(Object.fromEntries(changed.map((k) => [k, form[k].trim()]))),
    onSuccess: (updated) => {
      queryClient.setQueryData(['merchant'], updated);
      toast.success('Business details saved');
      void reload();
    },
    onError: (e) => setError(errorMessage(e)),
  });

  const set = (key: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => setForm((f) => ({ ...f, [key]: e.target.value }));
  const color = isHexColor(form.brandColor.trim()) ? form.brandColor.trim() : '#5b4cf0';
  const previewCurrency = currencyForCountry(form.countryCode) ?? 'USD';

  return (
    <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
      <div className="space-y-6">
        <Card>
          <CardHeader title="Business details" description="Shown to customers on the hosted checkout page and in receipts from your gateways." />
          <form
            className="space-y-5 p-5"
            onSubmit={(e) => {
              e.preventDefault();
              setError(null);
              if (valid && changed.length) save.mutate();
            }}
          >
            {!manage && (
              <Callout tone="info" title="View only">
                Ask an admin to change these details.
              </Callout>
            )}
            {error && <Callout tone="bad">{error}</Callout>}
            <fieldset disabled={!manage} className="space-y-5">
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="Business name" htmlFor="m-name" error={errors.name}>
                  <Input id="m-name" value={form.name} onChange={set('name')} maxLength={120} invalid={!!errors.name} />
                </Field>
                <Field label="Country" htmlFor="m-country">
                  <Select id="m-country" value={form.countryCode} onChange={set('countryCode')}>
                    <option value="">Not set</option>
                    {COUNTRIES.map(([code, name]) => (
                      <option key={code} value={code}>
                        {name}
                      </option>
                    ))}
                    {form.countryCode && !COUNTRIES.some(([code]) => code === form.countryCode) && <option value={form.countryCode}>{form.countryCode}</option>}
                  </Select>
                </Field>
                <Field label="Support email" htmlFor="m-email" optional error={errors.supportEmail} hint="Customers see it on checkout if something goes wrong.">
                  <Input id="m-email" type="email" value={form.supportEmail} onChange={set('supportEmail')} maxLength={255} placeholder="support@example.com" invalid={!!errors.supportEmail} />
                </Field>
                <Field label="Website" htmlFor="m-website" optional error={errors.websiteUrl}>
                  <Input id="m-website" type="url" value={form.websiteUrl} onChange={set('websiteUrl')} maxLength={500} placeholder="https://example.com" invalid={!!errors.websiteUrl} />
                </Field>
              </div>
              <Field
                label="Default return URL"
                htmlFor="m-return"
                optional
                error={errors.defaultReturnUrl}
                hint={
                  <>
                    Where checkout sends customers when a payment doesn’t set its own returnUrl. FluxPay appends <code className="font-mono">fluxpay_payment_id</code>,{' '}
                    <code className="font-mono">fluxpay_status</code> and <code className="font-mono">order_id</code>; confirm the status with the API or a webhook before fulfilling.
                  </>
                }
              >
                <Input id="m-return" type="url" value={form.defaultReturnUrl} onChange={set('defaultReturnUrl')} maxLength={1000} placeholder="https://example.com/checkout/complete" invalid={!!errors.defaultReturnUrl} />
              </Field>
              <Field label="Brand colour" error={errors.brandColor} hint="Used for buttons and accents on your checkout page.">
                <div className="flex flex-wrap items-center gap-3">
                  <div className="flex items-center gap-1.5" role="radiogroup" aria-label="Preset colours">
                    {SWATCHES.map((swatch) => {
                      const active = form.brandColor.toLowerCase() === swatch;
                      return (
                        <button
                          key={swatch}
                          type="button"
                          role="radio"
                          aria-checked={active}
                          aria-label={swatch}
                          onClick={() => setForm((f) => ({ ...f, brandColor: swatch }))}
                          className={clsx('relative flex h-7 w-7 items-center justify-center rounded-full transition-transform hover:scale-110', active && 'ring-2 ring-offset-2 ring-offset-surface')}
                          style={{ backgroundColor: swatch, ...(active ? { ['--tw-ring-color' as string]: swatch } : {}) }}
                        >
                          {active && (
                            <motion.span initial={{ scale: 0 }} animate={{ scale: 1 }}>
                              <Check className="h-3.5 w-3.5" style={{ color: readableTextOn(swatch) }} strokeWidth={3} />
                            </motion.span>
                          )}
                        </button>
                      );
                    })}
                  </div>
                  <div className="flex items-center gap-2">
                    <label className="relative h-9 w-9 cursor-pointer overflow-hidden rounded-lg ring-1 ring-inset ring-line" style={{ backgroundColor: color }}>
                      <input type="color" value={color} onChange={(e) => setForm((f) => ({ ...f, brandColor: e.target.value }))} className="absolute inset-0 cursor-pointer opacity-0" aria-label="Pick a custom colour" />
                    </label>
                    <Input value={form.brandColor} onChange={set('brandColor')} maxLength={7} placeholder="#5B4CF0" className="w-[110px] font-mono text-[12.5px]" invalid={!!errors.brandColor} aria-label="Brand colour hex" />
                  </div>
                </div>
              </Field>
            </fieldset>
            {manage && (
              <div className="flex items-center justify-end gap-2 border-t border-line pt-5">
                {changed.length > 0 && (
                  <Button variant="ghost" onClick={() => setForm(original)}>
                    Discard
                  </Button>
                )}
                <Button type="submit" variant="primary" loading={save.isPending} disabled={!valid || changed.length === 0}>
                  Save changes
                </Button>
              </div>
            )}
          </form>
        </Card>

        <Card>
          <CardHeader title="Account" />
          <div className="p-5">
            <DescriptionList
              columns={2}
              items={[
                { label: 'Merchant ID', value: <CopyField value={merchant.id} className="max-w-[340px]" /> },
                { label: 'Environment', value: <Badge tone={merchant.environment.toLowerCase() === 'production' ? 'good' : 'warn'}>{merchant.environment}</Badge> },
                { label: 'Status', value: <Badge tone={merchant.status === 'ACTIVE' ? 'good' : 'neutral'}>{merchant.status.toLowerCase()}</Badge> },
                { label: 'Created', value: formatDateTime(merchant.createdAt) },
              ]}
            />
          </div>
        </Card>
      </div>

      <div className="lg:sticky lg:top-20">
        <div className="mb-2 text-[12.5px] font-medium text-ink-3">Checkout preview</div>
        <motion.div layout className="overflow-hidden rounded-2xl bg-surface shadow-pop ring-1 ring-line">
          <motion.div className="h-1.5" animate={{ backgroundColor: color }} transition={{ duration: 0.3 }} />
          <div className="p-5">
            <div className="flex items-center gap-3">
              <motion.div
                className="flex h-10 w-10 items-center justify-center rounded-xl text-[14px] font-semibold"
                animate={{ backgroundColor: color, color: readableTextOn(color) }}
                transition={{ duration: 0.3 }}
              >
                {initials(form.name || merchant.name)}
              </motion.div>
              <div className="min-w-0">
                <div className="truncate text-[14px] font-semibold">{form.name || merchant.name}</div>
                <div className="truncate text-[12px] text-ink-3">{form.websiteUrl.replace(/^https?:\/\//, '') || 'Secure checkout'}</div>
              </div>
            </div>
            <div className="mt-6 text-[12px] text-ink-3">Amount due</div>
            <div className="mt-0.5 text-[28px] font-semibold tracking-tight tabular">{formatMoney(previewCurrency === 'JPY' ? 2500 : 249900, previewCurrency)}</div>
            <div className="mt-5 space-y-2">
              {['Card', 'UPI', 'Netbanking'].map((m, i) => (
                <div
                  key={m}
                  className="flex h-10 items-center justify-between rounded-lg px-3 text-[13px] ring-1 ring-inset"
                  style={i === 0 ? { backgroundColor: withAlpha(color, 0.06), boxShadow: `inset 0 0 0 1.5px ${color}` } : undefined}
                >
                  <span className={i === 0 ? 'font-medium' : 'text-ink-2'}>{m}</span>
                  <span className="h-3.5 w-3.5 rounded-full ring-1 ring-inset ring-line-strong" style={i === 0 ? { boxShadow: `inset 0 0 0 4px ${color}` } : undefined} />
                </div>
              ))}
            </div>
            <motion.div
              className="mt-5 flex h-11 items-center justify-center rounded-xl text-[14px] font-semibold"
              animate={{ backgroundColor: color, color: readableTextOn(color) }}
              transition={{ duration: 0.3 }}
            >
              Pay {formatMoney(previewCurrency === 'JPY' ? 2500 : 249900, previewCurrency)}
            </motion.div>
            <div className="mt-4 flex items-center justify-center gap-1.5 text-[11.5px] text-ink-3">
              <Lock className="h-3 w-3" /> Secured by FluxPay
            </div>
          </div>
        </motion.div>
        <p className="mt-2 text-[12px] text-ink-3">An illustration of your hosted checkout with sample values.</p>
      </div>
    </div>
  );
}
