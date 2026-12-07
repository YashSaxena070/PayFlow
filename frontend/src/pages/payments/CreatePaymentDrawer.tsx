import { useMemo, useRef, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { ChevronDown, CircleCheck, ExternalLink, Route } from 'lucide-react';
import { api, createIdempotencyTracker } from '../../lib/api';
import { useHomeCurrency } from '../../lib/hooks';
import type { Payment } from '../../lib/types';
import { formatMoney, methodLabel, toMinor } from '../../lib/format';
import { COMMON_CURRENCIES, PAYMENT_METHODS, PERMISSIONS } from '../../lib/meta';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Drawer } from '../../components/ui/Overlay';
import { Button } from '../../components/ui/Button';
import { Field, Input, KeyValueEditor, MoneyInput, Select, pairsToRecord } from '../../components/ui/Form';
import { Callout, errorMessage } from '../../components/ui/Feedback';
import { CopyField } from '../../components/ui/Data';
import { StatusBadge } from '../../components/ui/Badge';
import { ConnectorMark } from '../../components/ui/Brand';

const EXPIRY_OPTIONS = [
  { value: 15, label: '15 minutes' },
  { value: 30, label: '30 minutes' },
  { value: 60, label: '1 hour' },
  { value: 24 * 60, label: '24 hours' },
  { value: 7 * 24 * 60, label: '7 days' },
];

export function CreatePaymentDrawer({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [created, setCreated] = useState<Payment | null>(null);
  const close = () => {
    onClose();
    window.setTimeout(() => setCreated(null), 300);
  };
  return (
    <Drawer
      open={open}
      onClose={close}
      title={created ? 'Payment created' : 'Create a payment'}
      description={created ? undefined : 'FluxPay routes it to the best gateway and gives you a hosted checkout link to share with your customer.'}
    >
      <AnimatePresence mode="wait" initial={false}>
        {created ? (
          <motion.div key="done" initial={{ opacity: 0, x: 24 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0 }} transition={{ duration: 0.3 }}>
            <Created payment={created} onClose={close} onAnother={() => setCreated(null)} />
          </motion.div>
        ) : (
          <motion.div key="form" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0, x: -24 }} transition={{ duration: 0.2 }}>
            <PaymentForm onCreated={setCreated} onCancel={close} />
          </motion.div>
        )}
      </AnimatePresence>
    </Drawer>
  );
}

function PaymentForm({ onCreated, onCancel }: { onCreated: (payment: Payment) => void; onCancel: () => void }) {
  const queryClient = useQueryClient();
  const { can } = useAuth();
  const connectors = useQuery({ queryKey: ['connectors'], queryFn: api.connectors.list, enabled: can(PERMISSIONS.connectorsRead) });
  const tracker = useRef(createIdempotencyTracker());

  const usable = (connectors.data ?? []).filter((c) => c.enabled && c.usable);
  const currencies = useMemo(() => {
    const fromConnectors = usable.flatMap((c) => c.currencies);
    return Array.from(new Set([...COMMON_CURRENCIES, ...fromConnectors])).sort((a, b) => (COMMON_CURRENCIES.indexOf(a) + 1 || 99) - (COMMON_CURRENCIES.indexOf(b) + 1 || 99));
  }, [usable]);

  const [form, setForm] = useState({
    amount: '',
    currency: '',
    description: '',
    orderId: '',
    name: '',
    email: '',
    phone: '',
    method: '',
    connector: '',
    expires: 60,
    returnUrl: '',
  });
  const [metadata, setMetadata] = useState<[string, string][]>([]);
  const [advanced, setAdvanced] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const set = (key: keyof typeof form) => (event: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    setForm((f) => ({ ...f, [key]: key === 'expires' ? Number(event.target.value) : event.target.value }));

  // Until a currency is picked: the business's own if a live gateway takes it, else the first one that does.
  const homeCurrency = useHomeCurrency();
  const liveCurrencies = new Set(usable.flatMap((c) => c.currencies));
  const currency =
    form.currency ||
    (homeCurrency && (liveCurrencies.size === 0 || liveCurrencies.has(homeCurrency)) ? homeCurrency : null) ||
    COMMON_CURRENCIES.find((c) => liveCurrencies.has(c)) ||
    Array.from(liveCurrencies).sort()[0] ||
    'USD';

  const amountMinor = form.amount ? toMinor(form.amount, currency) : null;
  const amountInvalid = form.amount !== '' && (amountMinor === null || amountMinor <= 0);
  const supporting = usable.filter((c) => c.currencies.includes(currency));
  const requiredFields = Array.from(new Set(supporting.flatMap((c) => c.requiredCustomerFields)));

  const mutation = useMutation({
    mutationFn: async () => {
      const body = {
        amount: amountMinor ?? 0,
        currency,
        description: form.description.trim() || undefined,
        orderId: form.orderId.trim() || undefined,
        paymentMethod: form.method || undefined,
        customer:
          form.name.trim() || form.email.trim() || form.phone.trim()
            ? { name: form.name.trim() || undefined, email: form.email.trim() || undefined, phone: form.phone.trim() || undefined }
            : undefined,
        connector: form.connector || undefined,
        expiresInMinutes: form.expires,
        returnUrl: form.returnUrl.trim() || undefined,
        metadata: pairsToRecord(metadata),
      };
      return api.payments.create(body, tracker.current.keyFor(body));
    },
    onSuccess: (payment) => {
      tracker.current.reset();
      void queryClient.invalidateQueries({ queryKey: ['payments'] });
      void queryClient.invalidateQueries({ queryKey: ['analytics'] });
      onCreated(payment);
    },
    onError: (e) => {
      tracker.current.failed(e);
      setError(errorMessage(e));
    },
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    if (amountMinor === null || amountMinor <= 0) {
      setError('Enter an amount greater than zero.');
      return;
    }
    mutation.mutate();
  };

  return (
    <form onSubmit={submit} className="space-y-5">
      {error && <Callout tone="bad">{error}</Callout>}
      {connectors.data && usable.length === 0 && (
        <Callout tone="warn" title="No gateway is ready">
          Connect and enable a gateway under Connectors before creating payments.
        </Callout>
      )}

      <div className="grid grid-cols-[1fr_120px] gap-3">
        <Field label="Amount" htmlFor="amount" error={amountInvalid ? 'Enter a valid amount' : undefined}>
          <MoneyInput id="amount" currency={currency} value={form.amount} onChange={set('amount')} placeholder="0.00" invalid={amountInvalid} data-autofocus />
        </Field>
        <Field label="Currency" htmlFor="currency">
          <Select id="currency" value={currency} onChange={set('currency')}>
            {currencies.map((c) => (
              <option key={c} value={c}>
                {c}
              </option>
            ))}
          </Select>
        </Field>
      </div>
      {connectors.data && usable.length > 0 && (
        <p className="-mt-2 flex flex-wrap items-center gap-1.5 text-[12.5px] text-ink-3">
          {supporting.length > 0 ? (
            <>
              Can route to
              {supporting.map((c) => (
                <span key={c.code} className="inline-flex items-center gap-1 text-ink-2">
                  <ConnectorMark code={c.code} size="xs" /> {c.displayName}
                </span>
              ))}
            </>
          ) : (
            <span className="text-warn-text">None of your enabled gateways accept {currency}.</span>
          )}
        </p>
      )}

      <Field label="Description" htmlFor="description" optional hint="Shown to the customer on the payment page.">
        <Input id="description" value={form.description} onChange={set('description')} placeholder="Annual plan" maxLength={500} />
      </Field>
      <Field label="Order ID" htmlFor="orderId" optional hint="Your own reference. FluxPay generates one if you leave it empty.">
        <Input id="orderId" value={form.orderId} onChange={set('orderId')} placeholder="ORD-1001" maxLength={100} className="font-mono text-[13px]" />
      </Field>

      <fieldset className="space-y-3 rounded-xl bg-surface-2 p-4 ring-1 ring-inset ring-line">
        <legend className="sr-only">Customer</legend>
        <div className="text-[13px] font-semibold text-ink">Customer</div>
        {requiredFields.length > 0 && (
          <p className="text-[12.5px] text-ink-3">
            Some gateways for {currency} need: {requiredFields.map((f) => f.toLowerCase()).join(', ')}. Without them those gateways are skipped.
          </p>
        )}
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Name" htmlFor="cname">
            <Input id="cname" value={form.name} onChange={set('name')} placeholder="Asha Rao" autoComplete="off" />
          </Field>
          <Field label="Phone" htmlFor="cphone">
            <Input id="cphone" value={form.phone} onChange={set('phone')} placeholder="+91 98765 43210" autoComplete="off" />
          </Field>
        </div>
        <Field label="Email" htmlFor="cemail">
          <Input id="cemail" type="email" value={form.email} onChange={set('email')} placeholder="asha@example.com" autoComplete="off" />
        </Field>
      </fieldset>

      <Field label="Payment method" htmlFor="method">
        <Select id="method" value={form.method} onChange={set('method')}>
          <option value="">Let the customer choose</option>
          {PAYMENT_METHODS.map((m) => (
            <option key={m} value={m}>
              {methodLabel(m)}
            </option>
          ))}
        </Select>
      </Field>

      <div>
        <button type="button" onClick={() => setAdvanced((a) => !a)} className="inline-flex items-center gap-1.5 text-[13px] font-medium text-ink-2 hover:text-ink" aria-expanded={advanced}>
          <ChevronDown className={clsx('h-4 w-4 transition-transform', advanced && 'rotate-180')} />
          Advanced options
        </button>
        <AnimatePresence initial={false}>
          {advanced && (
            <motion.div initial={{ height: 0, opacity: 0 }} animate={{ height: 'auto', opacity: 1 }} exit={{ height: 0, opacity: 0 }} className="overflow-hidden">
              <div className="space-y-4 pt-4">
                <Field label="Gateway" htmlFor="connector" hint="Leave on automatic to let your routing rules decide.">
                  <Select id="connector" value={form.connector} onChange={set('connector')}>
                    <option value="">Automatic (routing rules)</option>
                    {usable.map((c) => (
                      <option key={c.code} value={c.code}>
                        {c.displayName}
                      </option>
                    ))}
                  </Select>
                </Field>
                <Field label="Link expires after" htmlFor="expires">
                  <Select id="expires" value={form.expires} onChange={set('expires')}>
                    {EXPIRY_OPTIONS.map((o) => (
                      <option key={o.value} value={o.value}>
                        {o.label}
                      </option>
                    ))}
                  </Select>
                </Field>
                <Field label="Return URL" htmlFor="returnUrl" optional hint="Where the customer goes after paying. Defaults to your business setting.">
                  <Input id="returnUrl" type="url" value={form.returnUrl} onChange={set('returnUrl')} placeholder="https://shop.example.com/thanks" />
                </Field>
                <Field label="Metadata" optional hint="Key-value pairs stored with the payment; routing rules can match on them.">
                  <KeyValueEditor value={metadata} onChange={setMetadata} keyPlaceholder="plan" valuePlaceholder="annual" />
                </Field>
              </div>
            </motion.div>
          )}
        </AnimatePresence>
      </div>

      <div className="sticky bottom-0 -mx-6 -mb-5 flex items-center justify-between gap-3 border-t border-line bg-surface/95 px-6 py-3.5 backdrop-blur">
        <span className="text-[13px] text-ink-3">
          {amountMinor && amountMinor > 0 ? (
            <>
              Charging <span className="font-semibold text-ink">{formatMoney(amountMinor, currency)}</span>
            </>
          ) : (
            'Enter an amount'
          )}
        </span>
        <div className="flex gap-2">
          <Button variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" loading={mutation.isPending} disabled={!amountMinor || amountMinor <= 0}>
            Create payment
          </Button>
        </div>
      </div>
    </form>
  );
}

function Created({ payment, onClose, onAnother }: { payment: Payment; onClose: () => void; onAnother: () => void }) {
  const navigate = useNavigate();
  const toast = useToast();
  return (
    <div className="flex flex-col items-center pt-4 text-center">
      <motion.div initial={{ scale: 0.5, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} transition={{ type: 'spring', stiffness: 380, damping: 18 }} className="relative">
        <div className="absolute inset-0 animate-pulse-ring rounded-full bg-good/30" />
        <div className="relative flex h-14 w-14 items-center justify-center rounded-full bg-good/15 text-good-text">
          <CircleCheck className="h-7 w-7" />
        </div>
      </motion.div>
      <div className="mt-4 text-[28px] font-semibold tracking-[-0.03em]">{formatMoney(payment.amount, payment.currency)}</div>
      <div className="mt-2 flex items-center gap-2">
        <StatusBadge status={payment.status} />
        {payment.connector && (
          <span className="inline-flex items-center gap-1.5 text-[13px] text-ink-3">
            via <ConnectorMark code={payment.connector} size="xs" />
          </span>
        )}
      </div>
      {payment.routing?.summary && (
        <p className="mt-3 inline-flex max-w-sm items-start gap-1.5 text-[12.5px] text-ink-3">
          <Route className="mt-0.5 h-3.5 w-3.5 shrink-0" />
          {payment.routing.summary}
        </p>
      )}

      {payment.checkoutUrl ? (
        <div className="mt-6 w-full text-left">
          <div className="label">Checkout link</div>
          <CopyField value={payment.checkoutUrl} />
          <p className="mt-2 text-[12.5px] text-ink-3">Send this link to your customer. It works until the payment completes or expires, and contains a secret, so share it only with them.</p>
          <div className="mt-4 flex flex-wrap gap-2">
            <Button
              variant="secondary"
              icon={<ExternalLink className="h-4 w-4" />}
              onClick={() => {
                window.open(payment.checkoutUrl!, '_blank', 'noopener');
                toast.info('Checkout opened in a new tab');
              }}
            >
              Open checkout
            </Button>
            <Button
              variant="primary"
              onClick={() => {
                onClose();
                navigate(`/payments/${payment.id}`);
              }}
            >
              View payment
            </Button>
          </div>
        </div>
      ) : (
        <div className="mt-6 w-full space-y-3 text-left">
          {payment.failureMessage && <Callout tone="bad">{payment.failureMessage}</Callout>}
          <Button
            variant="primary"
            className="w-full"
            onClick={() => {
              onClose();
              navigate(`/payments/${payment.id}`);
            }}
          >
            View payment
          </Button>
        </div>
      )}
      <button onClick={onAnother} className="mt-6 text-[13px] font-medium text-accent-text hover:underline">
        Create another payment
      </button>
    </div>
  );
}
