import { Outlet } from 'react-router-dom';
import { BookOpen } from 'lucide-react';
import { apiDocsUrl } from '../../lib/api';
import { PERMISSIONS } from '../../lib/meta';
import { useAuth } from '../../app/auth';
import { PageHeader } from '../../components/ui/Card';
import { buttonClass } from '../../components/ui/Button';
import { RouteTabs } from '../../components/ui/Tabs';

export default function DevelopersLayout() {
  const { can } = useAuth();
  const tabs = [
    can(PERMISSIONS.developersManage) && { to: '/developers/api-keys', label: 'API keys' },
    can(PERMISSIONS.eventsRead) && { to: '/developers/webhooks', label: 'Webhooks' },
    can(PERMISSIONS.eventsRead) && { to: '/developers/events', label: 'Events' },
    can(PERMISSIONS.eventsRead) && { to: '/developers/gateway-logs', label: 'Gateway logs' },
  ].filter((t): t is { to: string; label: string } => Boolean(t));

  return (
    <>
      <PageHeader
        title="Developers"
        description="Everything you need to integrate FluxPay: API keys, signed webhooks, the event log and raw gateway notifications."
        actions={
          <a href={apiDocsUrl} target="_blank" rel="noopener noreferrer" className={buttonClass('secondary', 'md')}>
            <BookOpen className="h-4 w-4" /> API reference
          </a>
        }
      />
      <RouteTabs items={tabs} layoutId="developers-tabs" className="mb-6" />
      <Outlet />
    </>
  );
}
