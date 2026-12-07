import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { ArrowLeft, Eye, KeyRound, Pencil, RefreshCw, Send, Trash2 } from 'lucide-react';
import { api } from '../../lib/api';
import type { Delivery, DeliveryStatus, WebhookEndpoint } from '../../lib/types';
import { formatDateTime, formatDuration, formatRelative } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { usePanel } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { useConfirm } from '../../app/confirm';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Switch } from '../../components/ui/Form';
import { Badge, StatusBadge } from '../../components/ui/Badge';
import { CopyField, DataTable, Pagination, type Column } from '../../components/ui/Data';
import { EmptyState, ErrorState, Skeleton, SkeletonRows } from '../../components/ui/Feedback';
import { Tabs } from '../../components/ui/Tabs';
import { ALL_EVENTS, DeliveryDrawer, DeliveryHealth, EndpointFormModal } from './webhookParts';

const PAGE_SIZE = 20;

export default function WebhookDetailPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const manage = can(PERMISSIONS.developersManage);
  const navigate = useNavigate();
  const toast = useToast();
  const confirm = useConfirm();
  const queryClient = useQueryClient();
  const editPanel = usePanel<true>();
  const deliveryPanel = usePanel<string>();
  const [status, setStatus] = useState<DeliveryStatus | ''>('');
  const [page, setPage] = useState(0);
  const [secret, setSecret] = useState<string | null>(null);

  const endpoint = useQuery({ queryKey: ['webhooks', id], queryFn: () => api.webhooks.get(id), refetchInterval: 30_000 });
  const deliveries = useQuery({
    queryKey: ['deliveries', id, status, page],
    queryFn: () => api.deliveries.list({ endpointId: id, status, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    refetchInterval: 15_000,
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['webhooks'] });
    void queryClient.invalidateQueries({ queryKey: ['deliveries'] });
  };

  const toggle = useMutation({
    mutationFn: (enabled: boolean) => api.webhooks.update(id, { enabled }),
    onSuccess: (e) => {
      queryClient.setQueryData(['webhooks', id], e);
      toast.success(e.enabled ? 'Endpoint enabled' : 'Endpoint disabled', e.enabled ? undefined : 'Events are not sent to it until you turn it back on.');
    },
    onError: (e) => toast.error(e, 'Could not update the endpoint'),
    onSettled: refresh,
  });

  const test = useMutation({
    mutationFn: () => api.webhooks.test(id),
    onSuccess: (d) => {
      if (d.status === 'SUCCEEDED') toast.success('Test event delivered', `HTTP ${d.lastResponseStatus} in ${formatDuration(d.lastDurationMs)}`);
      else toast.error(new Error(d.lastError ?? `The endpoint answered HTTP ${d.lastResponseStatus ?? '—'}`), 'Test event not delivered');
      setStatus('');
      setPage(0);
      deliveryPanel.show(d.id);
    },
    onError: (e) => toast.error(e, 'Could not send the test event'),
    onSettled: refresh,
  });

  const reveal = useMutation({
    mutationFn: () => api.webhooks.revealSecret(id),
    onSuccess: (r) => setSecret(r.secret),
    onError: (e) => toast.error(e, 'Could not reveal the secret'),
  });

  const rotate = useMutation({
    mutationFn: () => api.webhooks.rotateSecret(id),
    onSuccess: (r) => {
      setSecret(r.secret);
      toast.success('Signing secret rotated', 'Update your server with the new secret. The old one no longer verifies.');
    },
    onError: (e) => toast.error(e, 'Could not rotate the secret'),
  });

  const remove = useMutation({
    mutationFn: () => api.webhooks.remove(id),
    onSuccess: () => {
      toast.success('Endpoint deleted');
      void queryClient.invalidateQueries({ queryKey: ['webhooks'] });
      navigate('/developers/webhooks', { replace: true });
    },
    onError: (e) => toast.error(e, 'Could not delete the endpoint'),
  });

  if (endpoint.isError && !endpoint.data) {
    return (
      <Card>
        <ErrorState error={endpoint.error} onRetry={() => void endpoint.refetch()} />
      </Card>
    );
  }
  const e = endpoint.data;

  const columns: Column<Delivery>[] = [
    { key: 'event', header: 'Event', cell: (d) => <span className="font-mono text-[12.5px] text-ink">{d.eventType}</span> },
    { key: 'status', header: 'Status', cell: (d) => <StatusBadge status={d.status} /> },
    {
      key: 'response',
      header: 'Response',
      hideBelow: 'sm',
      cell: (d) =>
        d.lastResponseStatus ? (
          <span className={clsx('font-mono text-[12.5px]', d.lastResponseStatus >= 200 && d.lastResponseStatus < 300 ? 'text-good-text' : 'text-bad-text')}>{d.lastResponseStatus}</span>
        ) : (
          <span className="text-[12.5px] text-ink-3">{d.lastError ? 'No response' : '—'}</span>
        ),
    },
    { key: 'attempts', header: 'Attempts', hideBelow: 'md', align: 'right', cell: (d) => <span className="tabular text-ink-2">{d.attemptCount}</span> },
    { key: 'duration', header: 'Time', hideBelow: 'lg', align: 'right', cell: (d) => <span className="tabular text-ink-3">{formatDuration(d.lastDurationMs)}</span> },
    {
      key: 'when',
      header: 'Last attempt',
      align: 'right',
      cell: (d) => (
        <span className="whitespace-nowrap text-ink-3" title={formatDateTime(d.lastAttemptAt ?? d.createdAt, true)}>
          {formatRelative(d.lastAttemptAt ?? d.createdAt)}
        </span>
      ),
    },
  ];

  return (
    <div className="space-y-6">
      <div>
        <Link to="/developers/webhooks" className="inline-flex items-center gap-1.5 text-[13px] font-medium text-ink-3 hover:text-ink">
          <ArrowLeft className="h-3.5 w-3.5" /> Webhook endpoints
        </Link>
        {!e ? (
          <Skeleton className="mt-3 h-8 w-2/3" />
        ) : (
          <motion.div initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} className="mt-3 flex flex-wrap items-start justify-between gap-4">
            <div className="min-w-0">
              <h2 className="break-all font-mono text-[17px] font-medium text-ink">{e.url}</h2>
              <div className="mt-1.5 flex flex-wrap items-center gap-2 text-[13px] text-ink-3">
                {e.enabled ? <Badge tone="good">Enabled</Badge> : <Badge>Disabled</Badge>}
                {e.description && <span>{e.description}</span>}
                <span>Added {formatDateTime(e.createdAt)}</span>
              </div>
            </div>
            {manage && (
              <div className="flex flex-wrap items-center gap-2">
                <label className="mr-2 flex items-center gap-2 text-[13px] text-ink-2">
                  <Switch checked={e.enabled} onChange={(v) => toggle.mutate(v)} disabled={toggle.isPending} label="Endpoint enabled" />
                  Enabled
                </label>
                <Button icon={<Send className="h-4 w-4" />} loading={test.isPending} disabled={!e.enabled} onClick={() => test.mutate()}>
                  Send test event
                </Button>
                <Button icon={<Pencil className="h-4 w-4" />} onClick={() => editPanel.show(true)}>
                  Edit
                </Button>
                <Button
                  variant="danger-ghost"
                  icon={<Trash2 className="h-4 w-4" />}
                  loading={remove.isPending}
                  onClick={async () => {
                    const ok = await confirm({
                      title: 'Delete this endpoint?',
                      description: 'FluxPay stops sending events to it right away. Its delivery history is kept.',
                      confirmLabel: 'Delete endpoint',
                      tone: 'danger',
                    });
                    if (ok) remove.mutate();
                  }}
                >
                  Delete
                </Button>
              </div>
            )}
          </motion.div>
        )}
      </div>

      <div className="grid gap-6 lg:grid-cols-3">
        <Card padded>
          <div className="text-[12.5px] font-medium text-ink-3">Last 24 hours</div>
          {e ? (
            <>
              <DeliveryHealth stats={e.last24Hours} className="mt-3" />
              <dl className="mt-4 grid grid-cols-3 gap-2 text-center">
                {(
                  [
                    ['Delivered', e.last24Hours?.succeeded ?? 0, 'text-ink'],
                    ['Failed', e.last24Hours?.failed ?? 0, (e.last24Hours?.failed ?? 0) > 0 ? 'text-bad-text' : 'text-ink'],
                    ['Pending', e.last24Hours?.pending ?? 0, 'text-ink'],
                  ] as const
                ).map(([label, value, tone]) => (
                  <div key={label} className="rounded-lg bg-surface-2 py-2.5">
                    <dd className={clsx('text-[18px] font-semibold tabular', tone)}>{value}</dd>
                    <dt className="text-[12px] text-ink-3">{label}</dt>
                  </div>
                ))}
              </dl>
            </>
          ) : (
            <Skeleton className="mt-3 h-24" />
          )}
        </Card>

        <Card padded>
          <div className="flex items-center gap-2 text-[12.5px] font-medium text-ink-3">
            <KeyRound className="h-3.5 w-3.5" /> Signing secret
          </div>
          <p className="mt-2 text-[12.5px] leading-relaxed text-ink-3">Verify the FluxPay-Signature header with this secret before trusting an event.</p>
          <div className="mt-3">
            {secret ? (
              <CopyField value={secret} secret />
            ) : (
              <div className="flex h-9 items-center rounded-lg bg-surface-2 px-3 font-mono text-[12.5px] tracking-widest text-ink-3 ring-1 ring-inset ring-line">whsec_••••••••••••••••</div>
            )}
          </div>
          {manage && (
            <div className="mt-3 flex gap-2">
              {!secret && (
                <Button size="sm" icon={<Eye className="h-3.5 w-3.5" />} loading={reveal.isPending} onClick={() => reveal.mutate()}>
                  Reveal
                </Button>
              )}
              <Button
                size="sm"
                variant="ghost"
                icon={<RefreshCw className="h-3.5 w-3.5" />}
                loading={rotate.isPending}
                onClick={async () => {
                  const ok = await confirm({
                    title: 'Rotate the signing secret?',
                    description: 'The current secret stops verifying immediately. Deploy the new secret to your server right after rotating.',
                    confirmLabel: 'Rotate secret',
                    tone: 'danger',
                  });
                  if (ok) rotate.mutate();
                }}
              >
                Rotate
              </Button>
            </div>
          )}
        </Card>

        <Card padded>
          <div className="text-[12.5px] font-medium text-ink-3">Subscribed events</div>
          {e ? (
            e.events.includes(ALL_EVENTS) ? (
              <p className="mt-3 text-[13.5px] font-medium">All events, including ones added later</p>
            ) : (
              <div className="mt-3 flex flex-wrap gap-1.5">
                {e.events.map((type) => (
                  <span key={type} className="rounded-md bg-surface-3 px-1.5 py-0.5 font-mono text-[11.5px] text-ink-2">
                    {type}
                  </span>
                ))}
              </div>
            )
          ) : (
            <Skeleton className="mt-3 h-16" />
          )}
        </Card>
      </div>

      <Card>
        <CardHeader title="Deliveries" description="Every attempt to send an event to this endpoint." />
        <div className="px-5 pt-1">
          <Tabs
            value={status}
            onChange={(s) => {
              setStatus(s);
              setPage(0);
            }}
            layoutId="delivery-status"
            items={[
              { value: '' as DeliveryStatus | '', label: 'All' },
              { value: 'SUCCEEDED', label: 'Delivered' },
              { value: 'FAILED', label: 'Failed' },
              { value: 'PENDING', label: 'Retrying' },
            ]}
          />
        </div>
        {deliveries.isError && !deliveries.data ? (
          <ErrorState error={deliveries.error} onRetry={() => void deliveries.refetch()} />
        ) : !deliveries.data ? (
          <SkeletonRows columns={5} />
        ) : deliveries.data.items.length === 0 ? (
          <EmptyState compact icon={<Send />} title={status ? 'Nothing here' : 'No deliveries yet'} description={status ? 'No deliveries have this status.' : 'Deliveries show up here as events happen. Send a test event to try it now.'} />
        ) : (
          <>
            <DataTable columns={columns} rows={deliveries.data.items} rowKey={(d) => d.id} onRowClick={(d) => deliveryPanel.show(d.id)} dimmed={deliveries.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={deliveries.data.totalItems} totalPages={deliveries.data.totalPages} onPage={setPage} />
          </>
        )}
      </Card>

      {e && <EndpointFormModal key={editPanel.key} open={editPanel.open} onClose={editPanel.close} endpoint={e as WebhookEndpoint} />}
      <DeliveryDrawer key={deliveryPanel.key} open={deliveryPanel.open} deliveryId={deliveryPanel.value} canRetry={manage} onClose={deliveryPanel.close} />
    </div>
  );
}
