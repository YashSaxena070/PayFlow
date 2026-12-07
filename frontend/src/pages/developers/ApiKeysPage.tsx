import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AnimatePresence, motion } from 'framer-motion';
import { KeyRound, Plus, ShieldAlert } from 'lucide-react';
import { api, apiBase } from '../../lib/api';
import type { ApiKey, CreatedApiKey } from '../../lib/types';
import { formatDate, formatDateTime, formatRelative, pluralize } from '../../lib/format';
import { API_KEY_SCOPES, DEFAULT_API_KEY_SCOPES } from '../../lib/meta';
import { usePanel } from '../../lib/hooks';
import { useToast } from '../../app/toast';
import { useConfirm } from '../../app/confirm';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Checkbox, Field, Input, Select } from '../../components/ui/Form';
import { Badge, StatusBadge } from '../../components/ui/Badge';
import { CodeBlock, CopyField, DataTable, type Column } from '../../components/ui/Data';
import { Callout, EmptyState, ErrorState, SkeletonRows, errorMessage } from '../../components/ui/Feedback';
import { Modal } from '../../components/ui/Overlay';
import { Tabs } from '../../components/ui/Tabs';

const EXPIRY_OPTIONS = [
  { value: '', label: 'Never expires' },
  { value: '30', label: '30 days' },
  { value: '90', label: '90 days' },
  { value: '180', label: '180 days' },
  { value: '365', label: '1 year' },
];

export default function ApiKeysPage() {
  const toast = useToast();
  const confirm = useConfirm();
  const queryClient = useQueryClient();
  const panel = usePanel<true>();
  const keys = useQuery({ queryKey: ['api-keys'], queryFn: api.apiKeys.list });

  const revoke = useMutation({
    mutationFn: (key: ApiKey) => api.apiKeys.revoke(key.id),
    onSuccess: (key) => toast.success(`“${key.name}” revoked`, 'Requests that use this key are now rejected.'),
    onError: (e) => toast.error(e, 'Could not revoke the key'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ['api-keys'] }),
  });

  const sorted = [...(keys.data ?? [])].sort((a, b) => Number(b.status === 'ACTIVE') - Number(a.status === 'ACTIVE') || b.createdAt.localeCompare(a.createdAt));

  const columns: Column<ApiKey>[] = [
    {
      key: 'name',
      header: 'Key',
      cell: (k) => (
        <div className="min-w-0">
          <div className="truncate font-medium text-ink">{k.name}</div>
          <div className="mt-0.5 font-mono text-[12px] text-ink-3">{k.prefix}••••••••</div>
        </div>
      ),
    },
    {
      key: 'scopes',
      header: 'Access',
      hideBelow: 'md',
      cell: (k) => (
        <span className="text-ink-2" title={k.scopes.join(', ')}>
          {k.scopes.length === API_KEY_SCOPES.length ? 'Full API access' : pluralize(k.scopes.length, 'permission')}
        </span>
      ),
    },
    { key: 'status', header: 'Status', cell: (k) => <StatusBadge status={k.status} /> },
    {
      key: 'used',
      header: 'Last used',
      hideBelow: 'sm',
      cell: (k) => (
        <span className="whitespace-nowrap text-ink-3" title={k.lastUsedAt ? formatDateTime(k.lastUsedAt) : undefined}>
          {k.lastUsedAt ? formatRelative(k.lastUsedAt) : 'Never'}
        </span>
      ),
    },
    {
      key: 'expires',
      header: 'Expires',
      hideBelow: 'lg',
      cell: (k) => <span className="whitespace-nowrap text-ink-3">{k.revokedAt ? `Revoked ${formatDate(k.revokedAt)}` : k.expiresAt ? formatDate(k.expiresAt) : 'Never'}</span>,
    },
    {
      key: 'actions',
      header: <span className="sr-only">Actions</span>,
      align: 'right',
      cell: (k) =>
        k.status === 'ACTIVE' ? (
          <Button
            size="sm"
            variant="danger-ghost"
            loading={revoke.isPending && revoke.variables?.id === k.id}
            onClick={async () => {
              const ok = await confirm({
                title: `Revoke “${k.name}”?`,
                description: 'Any integration using this key stops working immediately. This cannot be undone.',
                confirmLabel: 'Revoke key',
                tone: 'danger',
              });
              if (ok) revoke.mutate(k);
            }}
          >
            Revoke
          </Button>
        ) : null,
    },
  ];

  return (
    <div className="space-y-6">
      <Card>
        <CardHeader
          title="Secret keys"
          description="Use these from your server to call the FluxPay API. Never put a secret key in a browser or mobile app."
          icon={<KeyRound />}
          actions={
            <Button variant="primary" size="sm" icon={<Plus className="h-4 w-4" />} onClick={() => panel.show(true)}>
              Create key
            </Button>
          }
        />
        {keys.isError && !keys.data ? (
          <ErrorState error={keys.error} onRetry={() => void keys.refetch()} />
        ) : !keys.data ? (
          <SkeletonRows rows={3} columns={5} />
        ) : sorted.length === 0 ? (
          <EmptyState
            compact
            icon={<KeyRound />}
            title="No API keys yet"
            description="Create a key to start creating payments from your backend."
            action={
              <Button variant="primary" icon={<Plus className="h-4 w-4" />} onClick={() => panel.show(true)}>
                Create key
              </Button>
            }
          />
        ) : (
          <DataTable columns={columns} rows={sorted} rowKey={(k) => k.id} />
        )}
      </Card>

      <Quickstart />

      <CreateKeyModal key={panel.key} open={panel.open} onClose={panel.close} />
    </div>
  );
}

function CreateKeyModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const queryClient = useQueryClient();
  const [name, setName] = useState('');
  const [scopes, setScopes] = useState<string[]>(DEFAULT_API_KEY_SCOPES);
  const [expiry, setExpiry] = useState('');
  const [created, setCreated] = useState<CreatedApiKey | null>(null);
  const [error, setError] = useState<string | null>(null);

  const create = useMutation({
    mutationFn: () => api.apiKeys.create({ name: name.trim(), scopes, expiresInDays: expiry ? Number(expiry) : undefined }),
    onSuccess: (result) => {
      setCreated(result);
      void queryClient.invalidateQueries({ queryKey: ['api-keys'] });
    },
    onError: (e) => setError(errorMessage(e)),
  });

  const canSubmit = name.trim().length > 0 && scopes.length > 0;

  return (
    <Modal
      open={open}
      onClose={onClose}
      dismissible={!created}
      size="lg"
      icon={created ? <ShieldAlert /> : <KeyRound />}
      title={created ? 'Copy your secret key now' : 'Create a secret key'}
      description={created ? 'For your security, FluxPay shows this key only once. Store it in your server’s secret manager.' : 'Give the key only the access your integration needs.'}
      footer={
        created ? (
          <Button variant="primary" onClick={onClose}>
            I’ve saved the key
          </Button>
        ) : (
          <>
            <Button variant="ghost" onClick={onClose}>
              Cancel
            </Button>
            <Button variant="primary" loading={create.isPending} disabled={!canSubmit} onClick={() => create.mutate()}>
              Create key
            </Button>
          </>
        )
      }
    >
      <AnimatePresence mode="wait" initial={false}>
        {created ? (
          <motion.div key="created" initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} className="space-y-4">
            <CopyField value={created.secret} secret />
            <div className="flex flex-wrap gap-1.5">
              {created.key.scopes.map((s) => (
                <Badge key={s}>{s}</Badge>
              ))}
            </div>
            <Callout tone="warn">If you lose it, revoke this key and create a new one. Anyone with the key can act on your account within its permissions.</Callout>
          </motion.div>
        ) : (
          <motion.form
            key="form"
            exit={{ opacity: 0, y: -8 }}
            className="space-y-5"
            onSubmit={(e) => {
              e.preventDefault();
              if (canSubmit) create.mutate();
            }}
          >
            {error && <Callout tone="bad">{error}</Callout>}
            <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_180px]">
              <Field label="Name" htmlFor="key-name" hint="Where it’s used, e.g. “Checkout server”.">
                <Input id="key-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={100} data-autofocus />
              </Field>
              <Field label="Expiry" htmlFor="key-expiry">
                <Select id="key-expiry" value={expiry} onChange={(e) => setExpiry(e.target.value)}>
                  {EXPIRY_OPTIONS.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.label}
                    </option>
                  ))}
                </Select>
              </Field>
            </div>
            <fieldset>
              <div className="mb-2 flex items-center justify-between">
                <legend className="label !mb-0">Permissions</legend>
                <div className="flex gap-3 text-[12.5px]">
                  <button type="button" className="font-medium text-accent-text hover:underline" onClick={() => setScopes(API_KEY_SCOPES.map((s) => s.scope))}>
                    Select all
                  </button>
                  <button type="button" className="font-medium text-ink-3 hover:text-ink" onClick={() => setScopes([])}>
                    Clear
                  </button>
                </div>
              </div>
              <div className="grid gap-3 rounded-xl bg-surface-2 p-4 ring-1 ring-inset ring-line sm:grid-cols-2">
                {API_KEY_SCOPES.map((s) => (
                  <Checkbox
                    key={s.scope}
                    checked={scopes.includes(s.scope)}
                    onChange={(checked) => setScopes(checked ? [...scopes, s.scope] : scopes.filter((x) => x !== s.scope))}
                    label={s.label}
                    description={s.description}
                  />
                ))}
              </div>
              {scopes.length === 0 && <p className="mt-2 text-[12.5px] text-bad-text">Pick at least one permission.</p>}
            </fieldset>
            <button type="submit" hidden />
          </motion.form>
        )}
      </AnimatePresence>
    </Modal>
  );
}

// ---- Quickstart ---------------------------------------------------------------------------------------------------

type Sample = 'curl' | 'node' | 'verify';

function Quickstart() {
  const [sample, setSample] = useState<Sample>('curl');
  const samples: Record<Sample, { title: string; code: string }> = {
    curl: {
      title: 'Create a payment',
      code: `curl ${apiBase}/api/v1/payments \\
  -H "Authorization: Bearer $FLUXPAY_SECRET_KEY" \\
  -H "Idempotency-Key: order_1042" \\
  -H "Content-Type: application/json" \\
  -d '{
    "amount": 49900,
    "currency": "INR",
    "orderId": "order_1042",
    "description": "Pro plan, yearly",
    "customer": { "email": "customer@example.com", "phone": "+919876543210" },
    "returnUrl": "https://shop.example.com/orders/1042"
  }'

# The response's data.checkoutUrl is the hosted checkout page.
# Redirect your customer there; FluxPay routes the payment and
# fails over between gateways for you.`,
    },
    node: {
      title: 'Node.js',
      code: `// Server-side: create the payment, then send the customer to checkout.
app.post('/checkout', async (req, res) => {
  const order = await orders.find(req.body.orderId);

  const response = await fetch('${apiBase}/api/v1/payments', {
    method: 'POST',
    headers: {
      Authorization: \`Bearer \${process.env.FLUXPAY_SECRET_KEY}\`,
      'Idempotency-Key': order.id, // retries never double-charge
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({
      amount: order.totalMinor, // in the smallest unit: paise, cents
      currency: order.currency,
      orderId: order.id,
      customer: { email: order.email, phone: order.phone },
      returnUrl: \`https://shop.example.com/orders/\${order.id}\`,
    }),
  });
  if (!response.ok) {
    const { error } = await response.json();
    return res.status(502).send(error.message);
  }
  const { data: payment } = await response.json();
  res.redirect(303, payment.checkoutUrl);
});`,
    },
    verify: {
      title: 'Verify webhooks',
      code: `import crypto from 'node:crypto';
import express from 'express';

const app = express();

// Use the raw body: the signature covers the exact bytes FluxPay sent.
app.post('/webhooks/fluxpay', express.raw({ type: 'application/json' }), (req, res) => {
  const header = req.get('FluxPay-Signature') ?? '';
  const parts = Object.fromEntries(header.split(',').map((p) => p.trim().split('=')));
  const timestamp = Number(parts.t);

  const expected = crypto
    .createHmac('sha256', process.env.FLUXPAY_WEBHOOK_SECRET) // whsec_...
    .update(\`\${parts.t}.\${req.body}\`)
    .digest();
  const received = Buffer.from(parts.v1 ?? '', 'hex');

  const valid =
    received.length === expected.length &&
    crypto.timingSafeEqual(received, expected) &&
    Math.abs(Date.now() / 1000 - timestamp) <= 300;
  if (!valid) return res.status(400).send('Invalid signature');

  const event = JSON.parse(req.body);
  if (event.type === 'payment.succeeded') {
    // Fulfil event.data.object.orderId. Events can arrive more than once:
    // use event.id (also in the FluxPay-Event-Id header) to skip repeats.
  }
  res.sendStatus(200);
});`,
    },
  };

  return (
    <Card>
      <CardHeader title="Integrate in three steps" description="Create a payment on your server, send the customer to the hosted checkout, and fulfil the order when the webhook arrives." />
      <div className="grid gap-6 p-5 lg:grid-cols-[260px_minmax(0,1fr)]">
        <ol className="space-y-5">
          {[
            ['Create a payment', 'POST /api/v1/payments with a secret key and an Idempotency-Key. FluxPay picks the gateway with your routing rules.'],
            ['Redirect to checkout', 'Send the customer to the payment’s checkoutUrl. FluxPay hosts the page, branded with your name and colour.'],
            ['Handle the webhook', 'Add an endpoint under Webhooks. Verify the FluxPay-Signature header, then fulfil on payment.succeeded.'],
          ].map(([title, text], i) => (
            <li key={title} className="flex gap-3">
              <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-accent/10 text-[12px] font-semibold text-accent-text">{i + 1}</span>
              <div>
                <div className="text-[13.5px] font-semibold">{title}</div>
                <p className="mt-0.5 text-[12.5px] leading-relaxed text-ink-3">{text}</p>
              </div>
            </li>
          ))}
        </ol>
        <div className="min-w-0">
          <Tabs
            value={sample}
            onChange={setSample}
            layoutId="quickstart-tabs"
            className="mb-3"
            items={(Object.keys(samples) as Sample[]).map((key) => ({ value: key, label: samples[key].title }))}
          />
          <AnimatePresence mode="wait" initial={false}>
            <motion.div key={sample} initial={{ opacity: 0, y: 4 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }} transition={{ duration: 0.18 }}>
              <CodeBlock code={samples[sample].code} />
            </motion.div>
          </AnimatePresence>
        </div>
      </div>
    </Card>
  );
}
