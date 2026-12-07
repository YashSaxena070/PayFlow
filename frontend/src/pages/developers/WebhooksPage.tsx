import { useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { motion } from 'framer-motion';
import { ChevronRight, Plus, Webhook } from 'lucide-react';
import { api } from '../../lib/api';
import { formatRelative } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { usePanel } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Badge } from '../../components/ui/Badge';
import { EmptyState, ErrorState, Skeleton } from '../../components/ui/Feedback';
import { DeliveryHealth, EndpointFormModal, eventsLabel } from './webhookParts';

export default function WebhooksPage() {
  const { can } = useAuth();
  const manage = can(PERMISSIONS.developersManage);
  const navigate = useNavigate();
  const panel = usePanel<true>();
  const endpoints = useQuery({ queryKey: ['webhooks'], queryFn: api.webhooks.list, refetchInterval: 30_000 });

  const add = manage && (
    <Button variant="primary" size="sm" icon={<Plus className="h-4 w-4" />} onClick={() => panel.show(true)}>
      Add endpoint
    </Button>
  );

  return (
    <>
      <Card>
        <CardHeader
          title="Webhook endpoints"
          description="FluxPay posts a signed event to each endpoint when a payment, refund or case changes. Failed deliveries are retried automatically with increasing delays."
          icon={<Webhook />}
          actions={add}
        />
        {endpoints.isError && !endpoints.data ? (
          <ErrorState error={endpoints.error} onRetry={() => void endpoints.refetch()} />
        ) : !endpoints.data ? (
          <div className="space-y-3 p-5">
            {[0, 1].map((i) => (
              <Skeleton key={i} className="h-14 rounded-xl" />
            ))}
          </div>
        ) : endpoints.data.length === 0 ? (
          <EmptyState
            compact
            icon={<Webhook />}
            title="No endpoints yet"
            description="Add an endpoint to hear about payments as they succeed or fail, instead of polling the API."
            action={add}
          />
        ) : (
          <ul className="divide-y divide-line">
            {endpoints.data.map((e, i) => (
              <motion.li key={e.id} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: i * 0.04 }}>
                <button
                  onClick={() => navigate(`/developers/webhooks/${e.id}`)}
                  className="group flex w-full items-center gap-4 px-5 py-4 text-left transition-colors hover:bg-surface-2"
                >
                  <span className="relative flex h-2.5 w-2.5 shrink-0">
                    {e.enabled && <span className="absolute inset-0 animate-pulse-ring rounded-full bg-good" />}
                    <span className={e.enabled ? 'relative h-2.5 w-2.5 rounded-full bg-good' : 'relative h-2.5 w-2.5 rounded-full bg-ink-3/50'} />
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="truncate font-mono text-[13px] text-ink">{e.url}</div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-[12.5px] text-ink-3">
                      {e.description && <span className="truncate">{e.description}</span>}
                      <span>{eventsLabel(e.events)}</span>
                      {!e.enabled && <Badge>Disabled</Badge>}
                      {e.last24Hours?.lastAttemptAt && <span>Last delivery {formatRelative(e.last24Hours.lastAttemptAt)}</span>}
                    </div>
                  </div>
                  <DeliveryHealth stats={e.last24Hours} className="hidden sm:block" />
                  <ChevronRight className="h-4 w-4 shrink-0 text-ink-3 transition-transform group-hover:translate-x-0.5" />
                </button>
              </motion.li>
            ))}
          </ul>
        )}
      </Card>
      <EndpointFormModal key={panel.key} open={panel.open} onClose={panel.close} />
    </>
  );
}
