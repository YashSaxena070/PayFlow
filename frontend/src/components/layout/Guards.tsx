import type { ReactNode } from 'react';
import { Navigate } from 'react-router-dom';
import { Lock } from 'lucide-react';
import { PERMISSIONS } from '../../lib/meta';
import { useAuth } from '../../app/auth';
import { Card } from '../ui/Card';
import { EmptyState } from '../ui/Feedback';
import { visibleNav } from './nav';

/** The first page the signed-in member may open, for redirects after sign-in. */
export function useHomePath(): string {
  const { can } = useAuth();
  return visibleNav(can)[0]?.items[0]?.to ?? '/settings';
}

/** Renders the page only for members whose role grants `permission`; otherwise explains why, or redirects home. */
export function RequirePermission({ permission, children, redirect = false }: { permission: string; children: ReactNode; redirect?: boolean }) {
  const { can, session } = useAuth();
  const home = useHomePath();
  if (can(permission)) return <>{children}</>;
  if (redirect && home !== '/dashboard') return <Navigate to={home} replace />;
  return (
    <Card className="mt-2">
      <EmptyState
        icon={<Lock />}
        title="You don’t have access to this page"
        description={
          session
            ? `Your role at ${session.merchant.name} (${session.role.toLowerCase()}) doesn’t include it. Ask an admin if you need access.`
            : 'Your role doesn’t include it.'
        }
      />
    </Card>
  );
}

/** /developers opens the first developer tool the member can use. */
export function DevelopersIndex() {
  const { can } = useAuth();
  if (can(PERMISSIONS.developersManage)) return <Navigate to="/developers/api-keys" replace />;
  if (can(PERMISSIONS.eventsRead)) return <Navigate to="/developers/webhooks" replace />;
  return <RequirePermission permission={PERMISSIONS.eventsRead}>{null}</RequirePermission>;
}
