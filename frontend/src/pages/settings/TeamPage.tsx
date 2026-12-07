import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { ShieldCheck, Trash2, UserPlus, Users } from 'lucide-react';
import { api } from '../../lib/api';
import type { AddMemberResponse, Role, RoleInfo, TeamMember } from '../../lib/types';
import { formatRelative, initials } from '../../lib/format';
import { usePanel } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { useConfirm } from '../../app/confirm';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button, IconButton } from '../../components/ui/Button';
import { Field, Input, Select } from '../../components/ui/Form';
import { Badge, StatusBadge } from '../../components/ui/Badge';
import { CopyField } from '../../components/ui/Data';
import { Callout, ErrorState, SkeletonRows, errorMessage } from '../../components/ui/Feedback';
import { Modal } from '../../components/ui/Overlay';

export default function TeamPage() {
  const { session } = useAuth();
  const toast = useToast();
  const confirm = useConfirm();
  const queryClient = useQueryClient();
  const panel = usePanel<true>();
  const members = useQuery({ queryKey: ['team'], queryFn: api.team.list });
  const roles = useQuery({ queryKey: ['team', 'roles'], queryFn: api.team.roles, staleTime: Infinity });

  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['team'] });

  const changeRole = useMutation({
    mutationFn: ({ member, role }: { member: TeamMember; role: Role }) => api.team.update(member.id, role),
    onSuccess: (m) => toast.success(`${m.fullName || m.email} is now ${roleLabel(roles.data, m.role)}`),
    onError: (e) => toast.error(e, 'Could not change the role'),
    onSettled: refresh,
  });

  const remove = useMutation({
    mutationFn: (member: TeamMember) => api.team.remove(member.id),
    onSuccess: () => toast.success('Member removed', 'They can no longer access this business.'),
    onError: (e) => toast.error(e, 'Could not remove the member'),
    onSettled: refresh,
  });

  return (
    <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_340px]">
      <Card>
        <CardHeader
          title="Members"
          description={`People who can sign in to ${session?.merchant.name ?? 'this business'}.`}
          icon={<Users />}
          actions={
            <Button variant="primary" size="sm" icon={<UserPlus className="h-4 w-4" />} onClick={() => panel.show(true)}>
              Add member
            </Button>
          }
        />
        {members.isError && !members.data ? (
          <ErrorState error={members.error} onRetry={() => void members.refetch()} />
        ) : !members.data ? (
          <SkeletonRows rows={3} columns={4} />
        ) : (
          <ul className="divide-y divide-line">
            <AnimatePresence initial={false}>
              {members.data.map((m, i) => (
                <motion.li
                  key={m.id}
                  layout
                  initial={{ opacity: 0, y: 6 }}
                  animate={{ opacity: 1, y: 0, transition: { delay: i * 0.03 } }}
                  exit={{ opacity: 0, x: -12 }}
                  className="flex flex-wrap items-center gap-4 px-5 py-3.5"
                >
                  <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-accent/10 text-[12.5px] font-semibold text-accent-text">{initials(m.fullName || m.email)}</div>
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span className="truncate text-[13.5px] font-medium">{m.fullName || m.email}</span>
                      {m.you && <Badge tone="accent">You</Badge>}
                      {m.status !== 'ACTIVE' && <StatusBadge status={m.status} />}
                    </div>
                    <div className="truncate text-[12.5px] text-ink-3">
                      {m.email} · {m.lastLoginAt ? `last signed in ${formatRelative(m.lastLoginAt)}` : 'never signed in'}
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5">
                    {m.you ? (
                      <span className="px-2 text-[13px] text-ink-2">{roleLabel(roles.data, m.role)}</span>
                    ) : (
                      <Select
                        value={m.role}
                        onChange={(e) => changeRole.mutate({ member: m, role: e.target.value as Role })}
                        disabled={changeRole.isPending && changeRole.variables?.member.id === m.id}
                        aria-label={`Role for ${m.email}`}
                        className="w-[150px]"
                      >
                        {(roles.data ?? [{ id: m.role, label: m.role } as RoleInfo]).map((r) => (
                          <option key={r.id} value={r.id}>
                            {r.label}
                          </option>
                        ))}
                      </Select>
                    )}
                    {!m.you && (
                      <IconButton
                        label={`Remove ${m.email}`}
                        size="sm"
                        onClick={async () => {
                          const ok = await confirm({
                            title: `Remove ${m.fullName || m.email}?`,
                            description: 'They lose access to this business right away. Their login stays active for other businesses.',
                            confirmLabel: 'Remove member',
                            tone: 'danger',
                          });
                          if (ok) remove.mutate(m);
                        }}
                      >
                        <Trash2 className="h-4 w-4" />
                      </IconButton>
                    )}
                  </div>
                </motion.li>
              ))}
            </AnimatePresence>
          </ul>
        )}
      </Card>

      <Card>
        <CardHeader title="Roles" description="What each role can do." icon={<ShieldCheck />} />
        <ul className="divide-y divide-line">
          {(roles.data ?? []).map((r) => (
            <li key={r.id} className="px-5 py-3.5">
              <div className="flex items-center justify-between gap-2">
                <span className="text-[13.5px] font-semibold">{r.label}</span>
                <span className="text-[12px] tabular text-ink-3">{r.permissions.length} permissions</span>
              </div>
              <p className="mt-0.5 text-[12.5px] leading-relaxed text-ink-3">{r.description}</p>
            </li>
          ))}
        </ul>
      </Card>

      <AddMemberModal key={panel.key} open={panel.open} roles={roles.data} onClose={panel.close} onAdded={refresh} />
    </div>
  );
}

function roleLabel(roles: RoleInfo[] | undefined, role: string) {
  return roles?.find((r) => r.id === role)?.label ?? role.charAt(0) + role.slice(1).toLowerCase();
}

function AddMemberModal({ open, roles, onClose, onAdded }: { open: boolean; roles: RoleInfo[] | undefined; onClose: () => void; onAdded: () => void }) {
  const [email, setEmail] = useState('');
  const [fullName, setFullName] = useState('');
  const [role, setRole] = useState<Role>('OPERATOR');
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<AddMemberResponse | null>(null);
  const emailValid = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());

  const add = useMutation({
    mutationFn: () => api.team.add({ email: email.trim(), fullName: fullName.trim() || undefined, role }),
    onSuccess: (r) => {
      setResult(r);
      onAdded();
    },
    onError: (e) => setError(errorMessage(e)),
  });

  return (
    <Modal
      open={open}
      onClose={onClose}
      dismissible={!result?.temporaryPassword}
      size="lg"
      icon={<UserPlus />}
      title={result ? 'Member added' : 'Add a team member'}
      description={result ? undefined : 'They sign in with their email. Pick the least access they need.'}
      footer={
        result ? (
          <Button variant="primary" onClick={onClose}>
            Done
          </Button>
        ) : (
          <>
            <Button variant="ghost" onClick={onClose}>
              Cancel
            </Button>
            <Button variant="primary" loading={add.isPending} disabled={!emailValid} onClick={() => add.mutate()}>
              Add member
            </Button>
          </>
        )
      }
    >
      <AnimatePresence mode="wait" initial={false}>
        {result ? (
          <motion.div key="done" initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} className="space-y-4">
            {result.temporaryPassword ? (
              <>
                <p className="text-[13.5px] leading-relaxed text-ink-2">
                  A login was created for <span className="font-medium text-ink">{result.member.email}</span>. Share this temporary password with them privately; it is shown only once.
                </p>
                <CopyField value={result.temporaryPassword} secret />
                <Callout tone="warn">Ask them to change it under Settings → Your account after they first sign in.</Callout>
              </>
            ) : (
              <p className="text-[13.5px] leading-relaxed text-ink-2">
                <span className="font-medium text-ink">{result.member.email}</span> already has a FluxPay login. They’ll find this business in the business switcher next time they sign in.
              </p>
            )}
          </motion.div>
        ) : (
          <motion.form
            key="form"
            exit={{ opacity: 0, y: -8 }}
            className="space-y-5"
            onSubmit={(e) => {
              e.preventDefault();
              if (emailValid) add.mutate();
            }}
          >
            {error && <Callout tone="bad">{error}</Callout>}
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Email" htmlFor="member-email">
                <Input id="member-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} maxLength={255} placeholder="name@company.com" data-autofocus />
              </Field>
              <Field label="Full name" htmlFor="member-name" optional>
                <Input id="member-name" value={fullName} onChange={(e) => setFullName(e.target.value)} maxLength={150} />
              </Field>
            </div>
            <div role="radiogroup" aria-label="Role" className="grid gap-2 sm:grid-cols-2">
              {(roles ?? []).map((r) => {
                const active = r.id === role;
                return (
                  <button
                    key={r.id}
                    type="button"
                    role="radio"
                    aria-checked={active}
                    onClick={() => setRole(r.id)}
                    className={clsx('relative flex flex-col items-start justify-start rounded-xl p-3.5 text-left ring-1 ring-inset transition-colors', active ? 'bg-accent/[0.06] ring-accent/50' : 'ring-line hover:ring-line-strong')}
                  >
                    {active && <motion.span layoutId="role-ring" className="absolute inset-0 rounded-xl ring-2 ring-accent" transition={{ type: 'spring', stiffness: 500, damping: 40 }} />}
                    <div className="text-[13.5px] font-semibold">{r.label}</div>
                    <div className="mt-0.5 text-[12px] leading-relaxed text-ink-3">{r.description}</div>
                  </button>
                );
              })}
            </div>
            <button type="submit" hidden />
          </motion.form>
        )}
      </AnimatePresence>
    </Modal>
  );
}

