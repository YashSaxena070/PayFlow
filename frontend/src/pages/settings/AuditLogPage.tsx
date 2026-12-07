import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Bot, History, KeyRound, Search, UserRound } from 'lucide-react';
import { api } from '../../lib/api';
import type { AuditLog } from '../../lib/types';
import { formatDateTime, formatRelative, humanize } from '../../lib/format';
import { useDebounced, usePanel, useQueryState } from '../../lib/hooks';
import { Card } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Input, Select } from '../../components/ui/Form';
import { DataTable, DescriptionList, JsonView, Pagination, type Column } from '../../components/ui/Data';
import { EmptyState, ErrorState, SkeletonRows } from '../../components/ui/Feedback';
import { Drawer } from '../../components/ui/Overlay';

const PAGE_SIZE = 30;

/** Resource types the API records; the filter is an exact match. */
const RESOURCE_TYPES = ['payment', 'refund', 'connector', 'routing_rule', 'api_key', 'webhook_endpoint', 'webhook_delivery', 'reconciliation_case', 'merchant', 'user'];

/** Known actions, offered as suggestions; any exact action name works. */
const KNOWN_ACTIONS = [
  'auth.login',
  'auth.password_changed',
  'payment.created',
  'payment.succeeded',
  'payment.failed',
  'payment.cancelled',
  'payment.expired',
  'refund.created',
  'refund.succeeded',
  'refund.failed',
  'connector.updated',
  'connector.verified',
  'connector.credentials_removed',
  'routing_rule.created',
  'routing_rule.updated',
  'routing_rule.deleted',
  'api_key.created',
  'api_key.revoked',
  'webhook_endpoint.created',
  'webhook_endpoint.updated',
  'webhook_endpoint.deleted',
  'webhook_endpoint.secret_revealed',
  'webhook_endpoint.secret_rotated',
  'webhook_delivery.retried',
  'reconciliation.run',
  'reconciliation_case.resolved',
  'merchant.updated',
  'team.member_added',
  'team.member_removed',
  'team.role_changed',
];

function ActorIcon({ type }: { type: string | null }) {
  const t = (type ?? '').toUpperCase();
  if (t === 'API_KEY') return <KeyRound className="h-3.5 w-3.5" />;
  if (t === 'SYSTEM') return <Bot className="h-3.5 w-3.5" />;
  return <UserRound className="h-3.5 w-3.5" />;
}

function resourceLink(log: AuditLog): string | null {
  if (!log.resourceId) return null;
  if (log.resourceType === 'payment') return `/payments/${log.resourceId}`;
  if (log.resourceType === 'webhook_endpoint') return `/developers/webhooks/${log.resourceId}`;
  if (log.resourceType === 'connector') return '/connectors';
  if (log.resourceType === 'routing_rule') return '/routing';
  return null;
}

export default function AuditLogPage() {
  const { values, page, set } = useQueryState(['action', 'resourceType', 'resourceId'] as const);
  const [action, setAction] = useState(values.action);
  const [resourceId, setResourceId] = useState(values.resourceId);
  const debouncedAction = useDebounced(action.trim(), 400);
  const debouncedId = useDebounced(resourceId.trim(), 400);
  const panel = usePanel<AuditLog>();

  useEffect(() => {
    if (debouncedAction !== values.action) set({ action: debouncedAction });
  }, [debouncedAction, values.action, set]);
  useEffect(() => {
    if (debouncedId !== values.resourceId) set({ resourceId: debouncedId });
  }, [debouncedId, values.resourceId, set]);

  const logs = useQuery({
    queryKey: ['audit', values.action, values.resourceType, values.resourceId, page],
    queryFn: () =>
      api.audit.list({ action: values.action || undefined, resourceType: values.resourceType || undefined, resourceId: values.resourceId || undefined, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });

  const filtered = Boolean(values.action || values.resourceType || values.resourceId);

  const columns: Column<AuditLog>[] = [
    { key: 'action', header: 'Action', cell: (l) => <span className="font-mono text-[12.5px] font-medium text-ink">{l.action}</span> },
    {
      key: 'actor',
      header: 'By',
      cell: (l) => (
        <span className="inline-flex max-w-[220px] items-center gap-1.5 text-ink-2">
          <span className="text-ink-3">
            <ActorIcon type={l.actorType} />
          </span>
          <span className="truncate">{l.actorLabel ?? humanize(l.actorType)}</span>
        </span>
      ),
    },
    {
      key: 'resource',
      header: 'Resource',
      hideBelow: 'md',
      cell: (l) =>
        l.resourceType ? (
          <span className="text-ink-3">
            {humanize(l.resourceType)}
            {l.resourceId && <span className="ml-1.5 font-mono text-[12px]">{l.resourceId.length > 12 ? `${l.resourceId.slice(0, 8)}…` : l.resourceId}</span>}
          </span>
        ) : (
          <span className="text-ink-3">—</span>
        ),
    },
    { key: 'ip', header: 'IP address', hideBelow: 'xl', cell: (l) => <span className="font-mono text-[12px] text-ink-3">{l.ipAddress ?? '—'}</span> },
    {
      key: 'when',
      header: 'When',
      align: 'right',
      cell: (l) => (
        <span className="whitespace-nowrap text-ink-3" title={formatDateTime(l.createdAt, true)}>
          {formatRelative(l.createdAt)}
        </span>
      ),
    },
  ];

  return (
    <>
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <div className="w-[240px]">
          <Input list="audit-actions" value={action} onChange={(e) => setAction(e.target.value)} placeholder="Action, e.g. api_key.created" aria-label="Action" className="font-mono text-[12.5px]" />
          <datalist id="audit-actions">
            {KNOWN_ACTIONS.map((a) => (
              <option key={a} value={a} />
            ))}
          </datalist>
        </div>
        <Select value={values.resourceType} onChange={(e) => set({ resourceType: e.target.value })} aria-label="Resource type" className="w-[190px]">
          <option value="">All resources</option>
          {RESOURCE_TYPES.map((t) => (
            <option key={t} value={t}>
              {humanize(t)}
            </option>
          ))}
        </Select>
        <div className="w-full max-w-[300px]">
          <Input leading={<Search className="h-4 w-4" />} value={resourceId} onChange={(e) => setResourceId(e.target.value)} placeholder="Resource ID" aria-label="Resource ID" className="font-mono text-[12.5px]" />
        </div>
        {filtered && (
          <Button
            variant="ghost"
            size="sm"
            onClick={() => {
              setAction('');
              setResourceId('');
              set({ action: null, resourceType: null, resourceId: null });
            }}
          >
            Clear filters
          </Button>
        )}
      </div>
      <Card>
        {logs.isError && !logs.data ? (
          <ErrorState error={logs.error} onRetry={() => void logs.refetch()} />
        ) : !logs.data ? (
          <SkeletonRows columns={5} />
        ) : logs.data.items.length === 0 ? (
          <EmptyState
            icon={<History />}
            title={filtered ? 'Nothing matches these filters' : 'No activity yet'}
            description={filtered ? 'Filters match exactly. Check the action name or the resource ID.' : 'Sign-ins, setting changes, refunds and other sensitive actions are recorded here.'}
          />
        ) : (
          <>
            <DataTable columns={columns} rows={logs.data.items} rowKey={(l) => l.id} onRowClick={panel.show} dimmed={logs.isPlaceholderData} />
            <Pagination page={page} size={PAGE_SIZE} totalItems={logs.data.totalItems} totalPages={logs.data.totalPages} onPage={(p) => set({ page: p })} />
          </>
        )}
      </Card>

      <Drawer open={panel.open} onClose={panel.close} title={panel.value ? <span className="font-mono text-[15px]">{panel.value.action}</span> : 'Activity'} description={panel.value ? formatDateTime(panel.value.createdAt, true) : undefined}>
        {panel.value && <AuditDetail log={panel.value} />}
      </Drawer>
    </>
  );
}

function AuditDetail({ log }: { log: AuditLog }) {
  const link = resourceLink(log);
  const hasMetadata = log.metadata && typeof log.metadata === 'object' && Object.keys(log.metadata as object).length > 0;
  return (
    <div className="space-y-6">
      <DescriptionList
        items={[
          {
            label: 'By',
            value: (
              <span className="inline-flex items-center gap-1.5">
                <ActorIcon type={log.actorType} /> {log.actorLabel ?? '—'} <span className="text-ink-3">· {humanize(log.actorType)}</span>
              </span>
            ),
          },
          {
            label: 'Resource',
            value: log.resourceType ? (
              <span>
                {humanize(log.resourceType)}{' '}
                {log.resourceId &&
                  (link ? (
                    <Link to={link} className="font-mono text-[12.5px] text-accent-text hover:underline">
                      {log.resourceId}
                    </Link>
                  ) : (
                    <span className="font-mono text-[12.5px]">{log.resourceId}</span>
                  ))}
              </span>
            ) : (
              '—'
            ),
          },
          { label: 'IP address', value: <span className="font-mono text-[12.5px]">{log.ipAddress ?? '—'}</span> },
          { label: 'Request ID', value: <span className="font-mono text-[12.5px]">{log.correlationId ?? '—'}</span> },
        ]}
      />
      <section>
        <h3 className="mb-2 text-[13.5px] font-semibold">Details</h3>
        {hasMetadata ? <JsonView value={log.metadata} /> : <p className="text-[13px] text-ink-3">No extra details were recorded.</p>}
      </section>
    </div>
  );
}
