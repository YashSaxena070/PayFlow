import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Radio, Search } from 'lucide-react';
import { api } from '../../lib/api';
import type { FluxEvent } from '../../lib/types';
import { formatDateTime, formatRelative, isUuid } from '../../lib/format';
import { useDebounced, usePanel, useQueryState } from '../../lib/hooks';
import { Card } from '../../components/ui/Card';
import { Input, Select } from '../../components/ui/Form';
import { Badge, StatusBadge } from '../../components/ui/Badge';
import { DataTable, DescriptionList, IdChip, JsonView, Pagination, type Column } from '../../components/ui/Data';
import { EmptyState, ErrorState, Skeleton, SkeletonRows } from '../../components/ui/Feedback';
import { Drawer } from '../../components/ui/Overlay';

const PAGE_SIZE = 25;

/** Where to look at the event's object: its payment (refunds and cases carry their payment's ID in the payload). */
function objectLink(e: FluxEvent): string | null {
  if (!e.objectId) return null;
  if (e.objectType === 'payment') return `/payments/${e.objectId}`;
  const object = (e.payload as { data?: { object?: { paymentId?: unknown } } } | null | undefined)?.data?.object;
  return typeof object?.paymentId === 'string' ? `/payments/${object.paymentId}` : null;
}

export default function EventsPage() {
  const { values, page, set } = useQueryState(['type', 'objectId'] as const);
  const [objectInput, setObjectInput] = useState(values.objectId);
  const debounced = useDebounced(objectInput.trim(), 350);
  const panel = usePanel<string>();

  useEffect(() => {
    if (debounced === values.objectId) return;
    if (debounced === '' || isUuid(debounced)) set({ objectId: debounced });
  }, [debounced, values.objectId, set]);

  const types = useQuery({ queryKey: ['events', 'types'], queryFn: api.events.types, staleTime: Infinity });
  const events = useQuery({
    queryKey: ['events', values.type, values.objectId, page],
    queryFn: () => api.events.list({ type: values.type || undefined, objectId: values.objectId || undefined, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
    refetchInterval: 15_000,
  });

  const invalidObject = objectInput.trim() !== '' && !isUuid(objectInput.trim());

  const columns: Column<FluxEvent>[] = [
    { key: 'type', header: 'Event', cell: (e) => <span className="font-mono text-[12.5px] font-medium text-ink">{e.type}</span> },
    { key: 'description', header: 'What happened', hideBelow: 'lg', cell: (e) => <span className="line-clamp-1 text-ink-3">{e.description ?? '—'}</span> },
    { key: 'object', header: 'Object', hideBelow: 'md', cell: (e) => (e.objectId ? <IdChip value={e.objectId} prefix={e.objectType ?? undefined} /> : <span className="text-ink-3">—</span>) },
    {
      key: 'relayed',
      header: 'Sent',
      hideBelow: 'sm',
      cell: (e) => (e.relayedAt ? <Badge tone="good">Queued for webhooks</Badge> : <StatusBadge status="PENDING" label="Waiting" />),
    },
    {
      key: 'created',
      header: 'Created',
      align: 'right',
      cell: (e) => (
        <span className="whitespace-nowrap text-ink-3" title={formatDateTime(e.createdAt, true)}>
          {formatRelative(e.createdAt)}
        </span>
      ),
    },
  ];

  return (
    <>
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Select value={values.type} onChange={(e) => set({ type: e.target.value })} aria-label="Event type" className="w-[240px]">
          <option value="">All event types</option>
          {(types.data ?? []).map((t) => (
            <option key={t.type} value={t.type}>
              {t.type}
            </option>
          ))}
          <option value="webhook.ping">webhook.ping</option>
        </Select>
        <div className="w-full max-w-[360px]">
          <Input
            leading={<Search className="h-4 w-4" />}
            value={objectInput}
            onChange={(e) => setObjectInput(e.target.value)}
            placeholder="Filter by payment, refund or case ID"
            aria-label="Object ID"
            invalid={invalidObject}
            className="font-mono text-[12.5px]"
          />
        </div>
        {invalidObject && <span className="text-[12.5px] text-bad-text">Paste a full ID</span>}
      </div>
      <Card>
        {events.isError && !events.data ? (
          <ErrorState error={events.error} onRetry={() => void events.refetch()} />
        ) : !events.data ? (
          <SkeletonRows columns={5} />
        ) : events.data.items.length === 0 ? (
          <EmptyState
            icon={<Radio />}
            title={values.type || values.objectId ? 'No matching events' : 'No events yet'}
            description="Events are recorded whenever a payment, refund or reconciliation case changes, and fan out to your webhook endpoints."
          />
        ) : (
          <>
            <DataTable columns={columns} rows={events.data.items} rowKey={(e) => e.id} onRowClick={(e) => panel.show(e.id)} dimmed={events.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={events.data.totalItems} totalPages={events.data.totalPages} onPage={(p) => set({ page: p })} />
          </>
        )}
      </Card>
      <EventDrawer key={panel.key} open={panel.open} eventId={panel.value} onClose={panel.close} />
    </>
  );
}

function EventDrawer({ open, eventId, onClose }: { open: boolean; eventId: string | null; onClose: () => void }) {
  const event = useQuery({ queryKey: ['event', eventId], queryFn: () => api.events.get(eventId!), enabled: open && eventId !== null });
  const e = event.data;
  const link = e ? objectLink(e) : null;
  return (
    <Drawer open={open} onClose={onClose} width="xl" title={e ? <span className="font-mono text-[15px]">{e.type}</span> : 'Event'} description={e?.description ?? undefined}>
      {event.isError ? (
        <ErrorState error={event.error} onRetry={() => void event.refetch()} />
      ) : !e ? (
        <div className="space-y-3">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} className="h-10" />
          ))}
        </div>
      ) : (
        <div className="space-y-6">
          <DescriptionList
            columns={2}
            items={[
              { label: 'Event ID', value: <span className="font-mono text-[12.5px]">{e.id}</span> },
              { label: 'Created', value: formatDateTime(e.createdAt, true) },
              {
                label: 'Object',
                value: e.objectId ? (
                  link ? (
                    <Link to={link} className="font-mono text-[12.5px] text-accent-text hover:underline">
                      {e.objectType} · {e.objectId.slice(0, 8)}
                    </Link>
                  ) : (
                    <span className="font-mono text-[12.5px]">
                      {e.objectType} · {e.objectId}
                    </span>
                  )
                ) : (
                  '—'
                ),
              },
              { label: 'Handed to webhooks', value: e.relayedAt ? formatDateTime(e.relayedAt, true) : 'Not yet' },
            ]}
          />
          <section>
            <h3 className="mb-2 text-[13.5px] font-semibold">Webhook deliveries</h3>
            {!e.deliveries || e.deliveries.length === 0 ? (
              <p className="text-[13px] text-ink-3">No endpoint was subscribed to this event.</p>
            ) : (
              <ul className="divide-y divide-line overflow-hidden rounded-xl ring-1 ring-inset ring-line">
                {e.deliveries.map((d) => (
                  <li key={d.id} className="flex items-center gap-3 px-3.5 py-2.5 text-[13px]">
                    <StatusBadge status={d.status} />
                    <Link to={`/developers/webhooks/${d.endpointId}`} className="min-w-0 flex-1 truncate font-mono text-[12px] text-ink-2 hover:text-accent-text hover:underline">
                      {d.endpointUrl ?? d.endpointId}
                    </Link>
                    <span className="shrink-0 tabular text-[12px] text-ink-3">
                      {d.lastResponseStatus ? `HTTP ${d.lastResponseStatus}` : d.lastError ? 'No response' : ''} · {d.attemptCount} {d.attemptCount === 1 ? 'attempt' : 'attempts'}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </section>
          <section>
            <h3 className="mb-2 text-[13.5px] font-semibold">Payload</h3>
            {e.payload !== undefined && e.payload !== null ? <JsonView value={e.payload} /> : <p className="text-[13px] text-ink-3">No payload stored.</p>}
          </section>
        </div>
      )}
    </Drawer>
  );
}
