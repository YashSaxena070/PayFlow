import { Outlet } from 'react-router-dom';
import { PERMISSIONS } from '../../lib/meta';
import { useAuth } from '../../app/auth';
import { PageHeader } from '../../components/ui/Card';
import { RouteTabs, type TabItem } from '../../components/ui/Tabs';

export default function SettingsLayout() {
  const { can, session } = useAuth();
  const tabs: TabItem[] = [
    { to: '/settings', label: 'Business', end: true },
    ...(can(PERMISSIONS.teamManage) ? [{ to: '/settings/team', label: 'Team' }] : []),
    { to: '/settings/security', label: 'Your account' },
    ...(can(PERMISSIONS.auditRead) ? [{ to: '/settings/audit-log', label: 'Audit log' }] : []),
  ];
  return (
    <>
      <PageHeader title="Settings" description={session ? `${session.merchant.name} · signed in as ${session.user.email}` : undefined} />
      <RouteTabs items={tabs} layoutId="settings-tabs" className="mb-6" />
      <Outlet />
    </>
  );
}
