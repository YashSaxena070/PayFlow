import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { RotateCw, Send, ShieldCheck, Webhook } from 'lucide-react';
import { api } from '../../lib/api';
import type { Delivery, DeliveryStats, WebhookEndpoint, WebhookSecret } from '../../lib/types';
import { formatDateTime, formatDuration, formatPercent, formatRelative } from '../../lib/format';
import { useToast } from '../../app/toast';
import { Button } from '../../components/ui/Button';
import { Checkbox, Field, Input, SegmentedControl } from '../../components/ui/Form';
import { Badge, StatusBadge } from '../../components/ui/Badge';
import { CopyField, DescriptionList, JsonView } from '../../components/ui/Data';
import { Callout, ErrorState, Skeleton, errorMessage } from '../../components/ui/Feedback';
import { Drawer, Modal } from '../../components/ui/Overlay';

export const ALL_EVENTS = '*';

export function eventsLabel(events: string[]) {
  if (events.includes(ALL_EVENTS)) return 'All events';
  return events.length === 1 ? events[0] : `${events.length} events`;
}

/** Shows how many recent deliveries got through: text first, with a thin bar for the delivered share. */
export function DeliveryHealth({ stats, className }: { stats: DeliveryStats | null; className?: string }) {
  const total = stats ? stats.succeeded + stats.failed + stats.pending : 0;
  if (!stats || total === 0) return <span className={clsx('text-[12.5px] text-ink-3', className)}>No deliveries in 24h</span>;
  const delivered = stats.succeeded / total;
  return (
    <div className={clsx('min-w-[140px]', className)}>
      <div className="flex items-baseline justify-between gap-3 text-[12.5px]">
        <span className="font-medium tabular text-ink">{formatPercent(delivered, delivered === 1 ? 0 : 1)} delivered</span>
        {stats.failed > 0 && <span className="tabular text-bad-text">{stats.failed} failed</span>}
      </div>
      <div className="mt-1.5 h-1 overflow-hidden rounded-full bg-surface-3" role="meter" aria-valuemin={0} aria-valuemax={100} aria-valuenow={Math.round(delivered * 100)} aria-label="Delivered in the last 24 hours">
        <motion.div className="h-full rounded-full bg-good" initial={{ width: 0 }} animate={{ width: `${delivered * 100}%` }} transition={{ duration: 0.7, ease: [0.16, 1, 0.3, 1] }} />
      </div>
    </div>
  );
}

/** Create or edit an endpoint. Creating returns the signing secret, which is shown once. */
export function EndpointFormModal({
  open,
  onClose,
  endpoint,
  onCreated,
}: {
  open: boolean;
  onClose: () => void;
  endpoint?: WebhookEndpoint;
  onCreated?: (result: WebhookSecret) => void;
}) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const types = useQuery({ queryKey: ['events', 'types'], queryFn: api.events.types, staleTime: Infinity });
  const [url, setUrl] = useState(endpoint?.url ?? '');
  const [description, setDescription] = useState(endpoint?.description ?? '');
  const [scope, setScope] = useState<'all' | 'some'>(endpoint && !endpoint.events.includes(ALL_EVENTS) ? 'some' : 'all');
  const [events, setEvents] = useState<string[]>(endpoint && !endpoint.events.includes(ALL_EVENTS) ? endpoint.events : ['payment.succeeded', 'payment.failed', 'refund.succeeded', 'refund.failed']);
  const [error, setError] = useState<string | null>(null);
  const [created, setCreated] = useState<WebhookSecret | null>(null);

  const urlValid = /^https?:\/\/[^\s/$.?#].[^\s]*$/i.test(url.trim());
  const selected = scope === 'all' ? [ALL_EVENTS] : events;
  const canSubmit = urlValid && selected.length > 0;

  const save = useMutation({
    mutationFn: () =>
      endpoint
        ? api.webhooks.update(endpoint.id, { url: url.trim(), description: description.trim(), events: selected }).then((e) => ({ endpoint: e, secret: '' }))
        : api.webhooks.create({ url: url.trim(), description: description.trim() || undefined, events: selected }),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: ['webhooks'] });
      if (endpoint) {
        toast.success('Endpoint updated');
        onClose();
      } else {
        setCreated(result);
        onCreated?.(result);
      }
    },
    onError: (e) => setError(errorMessage(e)),
  });

  const test = useMutation({
    mutationFn: (id: string) => api.webhooks.test(id),
    onSuccess: (d) =>
      d.status === 'SUCCEEDED'
        ? toast.success('Test event delivered', `Your endpoint answered HTTP ${d.lastResponseStatus} in ${formatDuration(d.lastDurationMs)}.`)
        : toast.error(new Error(d.lastError ?? `HTTP ${d.lastResponseStatus ?? '—'}`), 'Test event not delivered'),
    onError: (e) => toast.error(e, 'Could not send the test event'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ['deliveries'] }),
  });

  return (
    <Modal
      open={open}
      onClose={onClose}
      dismissible={!created}
      size="lg"
      icon={created ? <ShieldCheck /> : <Webhook />}
      title={created ? 'Endpoint added' : endpoint ? 'Edit endpoint' : 'Add a webhook endpoint'}
      description={
        created
          ? 'Copy the signing secret now and keep it on your server. You can reveal it again from the endpoint page.'
          : 'FluxPay sends a signed POST request to this URL whenever a subscribed event happens.'
      }
      footer={
        created ? (
          <>
            <Button variant="secondary" icon={<Send className="h-4 w-4" />} loading={test.isPending} onClick={() => test.mutate(created.endpoint.id)}>
              Send test event
            </Button>
            <Button variant="primary" onClick={onClose}>
              Done
            </Button>
          </>
        ) : (
          <>
            <Button variant="ghost" onClick={onClose}>
              Cancel
            </Button>
            <Button variant="primary" loading={save.isPending} disabled={!canSubmit} onClick={() => save.mutate()}>
              {endpoint ? 'Save changes' : 'Add endpoint'}
            </Button>
          </>
        )
      }
    >
      <AnimatePresence mode="wait" initial={false}>
        {created ? (
          <motion.div key="created" initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} className="space-y-4">
            <Field label="Signing secret">
              <CopyField value={created.secret} secret />
            </Field>
            <p className="text-[12.5px] leading-relaxed text-ink-3">
              Each request carries a <code className="font-mono text-ink-2">FluxPay-Signature</code> header: <code className="font-mono text-ink-2">t=&lt;timestamp&gt;,v1=&lt;hex&gt;</code>, where v1 is the HMAC-SHA256 of{' '}
              <code className="font-mono text-ink-2">t + "." + raw body</code> keyed with this secret.
            </p>
          </motion.div>
        ) : (
          <motion.form
            key="form"
            exit={{ opacity: 0, y: -8 }}
            className="space-y-5"
            onSubmit={(e) => {
              e.preventDefault();
              if (canSubmit) save.mutate();
            }}
          >
            {error && <Callout tone="bad">{error}</Callout>}
            <Field label="Endpoint URL" htmlFor="wh-url" hint="Must use https and be reachable from the internet." error={url && !urlValid ? 'Enter a full URL, e.g. https://api.example.com/webhooks/fluxpay' : undefined}>
              <Input id="wh-url" type="url" value={url} onChange={(e) => setUrl(e.target.value)} maxLength={1000} placeholder="https://api.example.com/webhooks/fluxpay" className="font-mono text-[12.5px]" data-autofocus />
            </Field>
            <Field label="Description" htmlFor="wh-description" optional>
              <Input id="wh-description" value={description} onChange={(e) => setDescription(e.target.value)} maxLength={255} placeholder="Order fulfilment service" />
            </Field>
            <Field label="Events">
              <SegmentedControl
                layoutId="wh-scope"
                value={scope}
                onChange={setScope}
                options={[
                  { value: 'all', label: 'All events' },
                  { value: 'some', label: 'Selected events' },
                ]}
              />
              <AnimatePresence initial={false}>
                {scope === 'some' && (
                  <motion.div initial={{ height: 0, opacity: 0 }} animate={{ height: 'auto', opacity: 1 }} exit={{ height: 0, opacity: 0 }} className="overflow-hidden">
                    <div className="mt-3 grid max-h-[300px] gap-3 overflow-y-auto rounded-xl bg-surface-2 p-4 ring-1 ring-inset ring-line">
                      {types.isError ? (
                        <ErrorState error={types.error} onRetry={() => void types.refetch()} />
                      ) : !types.data ? (
                        [0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-9" />)
                      ) : (
                        types.data.map((t) => (
                          <Checkbox
                            key={t.type}
                            checked={events.includes(t.type)}
                            onChange={(checked) => setEvents(checked ? [...events, t.type] : events.filter((x) => x !== t.type))}
                            label={<span className="font-mono text-[12.5px]">{t.type}</span>}
                            description={t.description}
                          />
                        ))
                      )}
                    </div>
                    {events.length === 0 && <p className="mt-2 text-[12.5px] text-bad-text">Pick at least one event.</p>}
                  </motion.div>
                )}
              </AnimatePresence>
            </Field>
            <button type="submit" hidden />
          </motion.form>
        )}
      </AnimatePresence>
    </Modal>
  );
}

/** A delivery with its request payload and the endpoint's response; failed deliveries can be retried. */
export function DeliveryDrawer({ open, deliveryId, canRetry, onClose }: { open: boolean; deliveryId: string | null; canRetry: boolean; onClose: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [view, setView] = useState<'request' | 'response'>('request');
  const delivery = useQuery({
    queryKey: ['delivery', deliveryId],
    queryFn: () => api.deliveries.get(deliveryId!),
    enabled: open && deliveryId !== null,
    refetchInterval: (q) => (q.state.data?.status === 'PENDING' ? 4000 : false),
  });

  const retry = useMutation({
    mutationFn: () => api.deliveries.retry(deliveryId!),
    onSuccess: (d: Delivery) => {
      if (d.status === 'SUCCEEDED') toast.success('Delivered', `HTTP ${d.lastResponseStatus} in ${formatDuration(d.lastDurationMs)}`);
      else if (d.status === 'PENDING') toast.info('Retry scheduled', 'FluxPay will send it again in a moment.');
      else toast.error(new Error(d.lastError ?? 'The endpoint did not accept the event.'), 'Still failing');
      queryClient.setQueryData(['delivery', deliveryId], (old: Delivery | undefined) => ({ ...old, ...d }));
      void queryClient.invalidateQueries({ queryKey: ['deliveries'] });
      void queryClient.invalidateQueries({ queryKey: ['webhooks'] });
    },
    onError: (e) => toast.error(e, 'Could not retry'),
  });

  const d = delivery.data;
  return (
    <Drawer
      open={open}
      onClose={onClose}
      width="xl"
      title={d ? <span className="font-mono text-[15px]">{d.eventType}</span> : 'Delivery'}
      description={d ? `Created ${formatDateTime(d.createdAt, true)}` : undefined}
      headerExtra={d && <StatusBadge status={d.status} />}
      footer={
        canRetry && d && d.status !== 'SUCCEEDED' ? (
          <Button variant="primary" icon={<RotateCw className="h-4 w-4" />} loading={retry.isPending} onClick={() => retry.mutate()}>
            Retry now
          </Button>
        ) : undefined
      }
    >
      {delivery.isError ? (
        <ErrorState error={delivery.error} onRetry={() => void delivery.refetch()} />
      ) : !d ? (
        <div className="space-y-3">
          {[0, 1, 2, 3].map((i) => (
            <Skeleton key={i} className="h-10" />
          ))}
        </div>
      ) : (
        <div className="space-y-6">
          {d.lastError && d.status !== 'SUCCEEDED' && <Callout tone="bad" title="Last attempt failed">{d.lastError}</Callout>}
          <DescriptionList
            columns={2}
            items={[
              { label: 'Endpoint', value: <span className="break-all font-mono text-[12.5px]">{d.endpointUrl ?? '—'}</span> },
              { label: 'Attempts', value: <span className="tabular">{d.attemptCount}</span> },
              {
                label: 'Response',
                value: d.lastResponseStatus ? (
                  <Badge tone={d.lastResponseStatus >= 200 && d.lastResponseStatus < 300 ? 'good' : 'bad'}>HTTP {d.lastResponseStatus}</Badge>
                ) : (
                  <span className="text-ink-3">No response</span>
                ),
              },
              { label: 'Duration', value: formatDuration(d.lastDurationMs) },
              { label: 'Last attempt', value: d.lastAttemptAt ? formatDateTime(d.lastAttemptAt, true) : 'Not sent yet' },
              { label: 'Next retry', value: d.nextAttemptAt ? `${formatRelative(d.nextAttemptAt)} · ${formatDateTime(d.nextAttemptAt)}` : '—', hidden: d.status !== 'PENDING' },
              { label: 'Event ID', value: <span className="font-mono text-[12.5px]">{d.eventId}</span> },
              { label: 'Delivery ID', value: <span className="font-mono text-[12.5px]">{d.id}</span> },
            ]}
          />
          <div>
            <SegmentedControl
              layoutId="delivery-view"
              size="sm"
              value={view}
              onChange={setView}
              options={[
                { value: 'request', label: 'Request body' },
                { value: 'response', label: 'Response body' },
              ]}
            />
            <div className="mt-3">
              {view === 'request' ? (
                d.payload !== undefined && d.payload !== null ? (
                  <JsonView value={d.payload} />
                ) : (
                  <p className="text-[13px] text-ink-3">The payload is no longer stored.</p>
                )
              ) : d.lastResponseBody ? (
                <pre className="max-h-[420px] overflow-auto whitespace-pre-wrap break-all rounded-xl bg-surface-2 p-4 font-mono text-[12px] leading-relaxed text-ink-2 ring-1 ring-inset ring-line">
                  {d.lastResponseBody}
                </pre>
              ) : (
                <p className="text-[13px] text-ink-3">The endpoint returned an empty body.</p>
              )}
            </div>
          </div>
        </div>
      )}
    </Drawer>
  );
}
