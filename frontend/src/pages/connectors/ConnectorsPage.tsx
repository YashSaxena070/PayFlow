import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { Activity, BookOpen, CircleCheck, CircleX, ExternalLink, KeyRound, PlugZap, ShieldCheck, Trash2, Webhook } from 'lucide-react';
import { api } from '../../lib/api';
import type { Connector, ConnectorVerification } from '../../lib/types';
import { formatDateTime, formatDuration, formatPercent, methodLabel } from '../../lib/format';
import { PERMISSIONS } from '../../lib/meta';
import { usePanel } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Card, PageHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Field, Input, SegmentedControl, Switch } from '../../components/ui/Form';
import { Badge, LiveDot, ModeBadge } from '../../components/ui/Badge';
import { ConnectorMark } from '../../components/ui/Brand';
import { CopyField } from '../../components/ui/Data';
import { Callout, ErrorState, Skeleton, errorMessage } from '../../components/ui/Feedback';
import { Drawer } from '../../components/ui/Overlay';

function connectorState(c: Connector): { label: string; tone: 'good' | 'warn' | 'bad' | 'neutral' } {
  if (!c.configured) return { label: 'Not connected', tone: 'neutral' };
  if (!c.enabled) return { label: 'Disabled', tone: 'neutral' };
  if (!c.usable) return { label: 'Unavailable', tone: 'bad' };
  if (c.circuit?.state === 'OPEN') return { label: 'Paused · failing', tone: 'bad' };
  if (c.circuit?.state === 'HALF_OPEN') return { label: 'Recovering', tone: 'warn' };
  return { label: 'Active', tone: 'good' };
}

const INTEGRATION_LABELS: Record<string, string> = { REDIRECT: 'Hosted page (redirect)', FORM_POST: 'Hosted page (form post)', SDK: 'Gateway checkout SDK' };

export default function ConnectorsPage() {
  const { can } = useAuth();
  const toast = useToast();
  const queryClient = useQueryClient();
  const panel = usePanel<string>();
  const connectors = useQuery({ queryKey: ['connectors'], queryFn: api.connectors.list, refetchInterval: 30_000 });
  const manage = can(PERMISSIONS.connectorsManage);

  const toggle = useMutation({
    mutationFn: ({ code, enabled }: { code: string; enabled: boolean }) => api.connectors.update(code, { enabled }),
    onMutate: async ({ code, enabled }) => {
      await queryClient.cancelQueries({ queryKey: ['connectors'] });
      const previous = queryClient.getQueryData<Connector[]>(['connectors']);
      queryClient.setQueryData<Connector[]>(['connectors'], (list) => list?.map((c) => (c.code === code ? { ...c, enabled } : c)));
      return { previous };
    },
    onError: (e, _vars, context) => {
      if (context?.previous) queryClient.setQueryData(['connectors'], context.previous);
      toast.error(e, 'Could not update the connector');
    },
    onSuccess: (c) => toast.success(`${c.displayName} ${c.enabled ? 'enabled' : 'disabled'}`),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: ['connectors'] }),
  });

  const selected = connectors.data?.find((c) => c.code === panel.value) ?? null;
  const active = connectors.data?.filter((c) => c.configured && c.enabled && c.usable).length ?? 0;

  return (
    <>
      <PageHeader
        title="Connectors"
        description="The payment gateways FluxPay can route to. Credentials are encrypted at rest and never shown again after you save them."
        actions={connectors.data && <Badge tone={active > 0 ? 'good' : 'warn'}>{active} of {connectors.data.length} active</Badge>}
      />

      {connectors.isError && !connectors.data ? (
        <Card>
          <ErrorState error={connectors.error} onRetry={() => void connectors.refetch()} />
        </Card>
      ) : !connectors.data ? (
        <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
          {[0, 1, 2, 3, 4].map((i) => (
            <Skeleton key={i} className="h-[210px] rounded-xl" />
          ))}
        </div>
      ) : (
        <motion.div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3" initial="hidden" animate="show" variants={{ hidden: {}, show: { transition: { staggerChildren: 0.05 } } }}>
          {[...connectors.data]
            .sort((a, b) => Number(b.configured) - Number(a.configured) || a.priority - b.priority)
            .map((c) => {
              const state = connectorState(c);
              return (
                <motion.div
                  key={c.code}
                  variants={{ hidden: { opacity: 0, y: 12 }, show: { opacity: 1, y: 0, transition: { duration: 0.4, ease: [0.16, 1, 0.3, 1] } } }}
                  whileHover={{ y: -2 }}
                  transition={{ type: 'spring', stiffness: 400, damping: 30 }}
                >
                  <Card className="group flex h-full cursor-pointer flex-col p-5 transition-shadow hover:shadow-pop" as="article">
                    <div
                      role="button"
                      tabIndex={0}
                      onClick={() => panel.show(c.code)}
                      onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && (e.preventDefault(), panel.show(c.code))}
                      className="flex flex-1 flex-col outline-none"
                      aria-label={`Configure ${c.displayName}`}
                    >
                      <div className="flex items-start gap-3">
                        <ConnectorMark code={c.code} size="lg" />
                        <div className="min-w-0 flex-1">
                          <div className="flex items-center gap-2">
                            <h3 className="truncate text-[15px] font-semibold">{c.displayName}</h3>
                            {c.configured && <ModeBadge mode={c.mode} />}
                          </div>
                          <div className="mt-1 flex items-center gap-1.5 text-[12.5px] text-ink-3">
                            <LiveDot tone={state.tone === 'good' ? 'good' : state.tone === 'bad' ? 'bad' : state.tone === 'warn' ? 'warn' : 'neutral'} />
                            {state.label}
                          </div>
                        </div>
                      </div>
                      {c.unavailableReason && c.configured && <p className="mt-3 text-[12.5px] text-bad-text">{c.unavailableReason}</p>}
                      <div className="mt-4 flex flex-wrap gap-1.5">
                        {c.methods.slice(0, 5).map((m) => (
                          <span key={m} className="rounded-md bg-surface-3 px-1.5 py-0.5 text-[11.5px] text-ink-2">
                            {methodLabel(m)}
                          </span>
                        ))}
                      </div>
                      <div className="mt-auto flex items-center gap-4 pt-5 text-[12px] text-ink-3">
                        <span>
                          {c.currencies.length} {c.currencies.length === 1 ? 'currency' : 'currencies'}
                        </span>
                        {c.configured && (
                          <>
                            <span>Priority {c.priority}</span>
                            <span>Weight {c.weight}</span>
                          </>
                        )}
                      </div>
                    </div>
                    <div className="mt-4 flex items-center justify-between border-t border-line pt-4">
                      <button onClick={() => panel.show(c.code)} className="text-[13px] font-medium text-accent-text hover:underline">
                        {c.configured ? 'Configure' : 'Connect'}
                      </button>
                      {c.configured && manage && (
                        <Switch checked={c.enabled} onChange={(enabled) => toggle.mutate({ code: c.code, enabled })} label={`${c.enabled ? 'Disable' : 'Enable'} ${c.displayName}`} />
                      )}
                    </div>
                  </Card>
                </motion.div>
              );
            })}
        </motion.div>
      )}

      <ConnectorDrawer key={panel.key} open={panel.open} connector={selected} canManage={manage} onClose={panel.close} />
    </>
  );
}

function ConnectorDrawer({ open, connector: c, canManage, onClose }: { open: boolean; connector: Connector | null; canManage: boolean; onClose: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const { session } = useAuth();
  const mfaOn = Boolean(session?.user.mfaEnabled);
  const [credentials, setCredentials] = useState<Record<string, string>>({});
  const [currentPassword, setCurrentPassword] = useState('');
  const [otp, setOtp] = useState('');
  // Removing keys stops payments on this gateway, so it asks for the same confirmation as changing them.
  const [removing, setRemoving] = useState(false);
  const [removePassword, setRemovePassword] = useState('');
  const [removeOtp, setRemoveOtp] = useState('');
  const typingKeys = Object.values(credentials).some((v) => v.trim() !== '');
  const [mode, setMode] = useState<'TEST' | 'LIVE'>(c?.mode ?? 'TEST');
  const [priority, setPriority] = useState(String(c?.priority ?? 100));
  const [weight, setWeight] = useState(String(c?.weight ?? 100));
  const [error, setError] = useState<string | null>(null);
  const [verification, setVerification] = useState<ConnectorVerification | null>(null);

  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['connectors'] });

  const save = useMutation({
    mutationFn: async () => {
      const typed = Object.fromEntries(Object.entries(credentials).filter(([, v]) => v.trim() !== '').map(([k, v]) => [k, v.trim()]));
      const firstConnect = !c!.configured && Object.keys(typed).length > 0;
      const updated = await api.connectors.update(c!.code, {
        mode: c!.modeFromCredentials ? undefined : mode,
        priority: Number(priority),
        weight: Number(weight),
        credentials: Object.keys(typed).length ? typed : undefined,
        // Step-up: the API refuses new gateway keys without the signed-in user's current password.
        currentPassword: Object.keys(typed).length ? currentPassword : undefined,
        otp: Object.keys(typed).length && mfaOn ? otp.trim() : undefined,
        // The API switches a connector on when it first gets credentials; hold that until they are checked.
        enabled: firstConnect ? false : undefined,
      });
      if (!firstConnect) return { updated, firstCheck: null };
      // A new connector is switched on only once the gateway accepts its credentials, so a typo never
      // reaches live routing.
      const firstCheck = await api.connectors.verify(c!.code);
      return { updated: firstCheck.valid ? await api.connectors.update(c!.code, { enabled: true }) : updated, firstCheck };
    },
    onSuccess: ({ updated, firstCheck }) => {
      setCredentials({});
      setCurrentPassword('');
      setOtp('');
      setError(null);
      refresh();
      if (firstCheck) {
        setVerification(firstCheck);
        if (firstCheck.valid) toast.success(`${updated.displayName} connected`, 'Payments can route to it now.');
        return;
      }
      toast.success(`${updated.displayName} saved`);
      if (updated.configured) verify.mutate();
    },
    onError: (e) => {
      setError(errorMessage(e));
      refresh();
    },
  });

  const verify = useMutation({
    mutationFn: () => api.connectors.verify(c!.code),
    onSuccess: (result) => {
      setVerification(result);
      refresh();
    },
    onError: (e) => setError(errorMessage(e)),
  });

  const remove = useMutation({
    mutationFn: () =>
      api.connectors.removeCredentials(c!.code, { currentPassword: removePassword, otp: mfaOn ? removeOtp.trim() : undefined }),
    onSuccess: () => {
      toast.success('Credentials removed');
      setRemoving(false);
      setRemovePassword('');
      setRemoveOtp('');
      setVerification(null);
      refresh();
    },
    onError: (e) => toast.error(e),
  });

  const priorityValid = /^\d+$/.test(priority) && Number(priority) >= 1 && Number(priority) <= 100;
  const weightValid = /^\d+$/.test(weight) && Number(weight) >= 0 && Number(weight) <= 100;
  const missingRequired = c ? !c.configured && c.credentialFields.some((f) => f.required && !f.set && !credentials[f.key]?.trim()) : false;

  return (
    <Drawer
      open={open && c !== null}
      onClose={onClose}
      width="lg"
      title={
        c ? (
          <span className="flex items-center gap-3">
            <ConnectorMark code={c.code} size="md" />
            {c.displayName}
          </span>
        ) : (
          ''
        )
      }
      description={c ? INTEGRATION_LABELS[c.nextActionType] ?? c.integration : undefined}
      footer={
        c && canManage ? (
          <>
            {c.configured && (
              <Button variant="secondary" icon={<ShieldCheck className="h-4 w-4" />} loading={verify.isPending} onClick={() => verify.mutate()} className="mr-auto">
                Test connection
              </Button>
            )}
            <Button variant="ghost" onClick={onClose}>
              Close
            </Button>
            <Button variant="primary" loading={save.isPending} disabled={!priorityValid || !weightValid || missingRequired || (typingKeys && (currentPassword === '' || (mfaOn && otp.trim() === '')))} onClick={() => save.mutate()}>
              {c.configured ? 'Save changes' : 'Connect'}
            </Button>
          </>
        ) : undefined
      }
    >
      {c && (
        <div className="space-y-6">
          {error && <Callout tone="bad">{error}</Callout>}
          {verification && (
            <motion.div initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }}>
              <Callout tone={verification.valid ? 'good' : 'bad'} title={verification.valid ? 'Connection works' : 'Connection failed'}>
                {verification.message} · {formatDuration(verification.latencyMs)}
                {verification.mode && ` · ${verification.mode.toLowerCase()} mode`}
                {!verification.valid && !c.enabled && (
                  <span className="mt-1 block">{c.displayName} stays off until the connection works. Correct the credentials and save again.</span>
                )}
              </Callout>
            </motion.div>
          )}

          <section className="grid grid-cols-2 gap-3">
            <StatusTile label="Status" value={connectorState(c).label} icon={c.usable && c.enabled ? <CircleCheck className="h-4 w-4 text-good-text" /> : <CircleX className="h-4 w-4 text-ink-3" />} />
            <StatusTile
              label="Health"
              value={
                !c.circuit || (c.circuit.state === 'CLOSED' && c.circuit.recentCalls === 0)
                  ? 'No traffic yet'
                  : c.circuit.state === 'CLOSED'
                    ? `Healthy${c.circuit.failureRate !== null ? ` · ${formatPercent(c.circuit.failureRate / 100)} errors` : ''}`
                    : c.circuit.state === 'OPEN'
                      ? 'Paused after repeated failures'
                      : 'Testing recovery'
              }
              icon={
                <Activity
                  className={clsx(
                    'h-4 w-4',
                    c.circuit?.state === 'OPEN'
                      ? 'text-bad-text'
                      : c.circuit?.state === 'HALF_OPEN'
                        ? 'text-warn-text'
                        : c.circuit && c.circuit.recentCalls > 0
                          ? 'text-good-text'
                          : 'text-ink-3',
                  )}
                />
              }
            />
          </section>
          {c.unavailableReason && <Callout tone="warn">{c.unavailableReason}</Callout>}
          {c.credentialSource === 'PLATFORM' && (
            <Callout tone="info">This connector uses the platform’s own gateway account from the server environment. Save your own credentials to use your account instead.</Callout>
          )}

          <section>
            <h3 className="mb-1 flex items-center gap-2 text-[14px] font-semibold">
              <KeyRound className="h-4 w-4 text-ink-3" /> Credentials
            </h3>
            <p className="mb-4 text-[12.5px] text-ink-3">
              {c.credentialSource === 'MERCHANT' ? (
                <>
                  {c.credentialsHint && (
                    <>
                      Saved key <span className="font-mono text-ink-2">{c.credentialsHint}</span>.{' '}
                    </>
                  )}
                  Leave a field empty to keep its saved value.
                </>
              ) : (
                'Find these in your gateway dashboard.'
              )}
            </p>
            <div className="space-y-3.5">
              {c.credentialFields.map((field) => (
                <Field
                  key={field.key}
                  label={
                    <span className="inline-flex items-center gap-2">
                      {field.label}
                      {field.set && <Badge tone="good">Saved</Badge>}
                    </span>
                  }
                  htmlFor={`cred-${field.key}`}
                  optional={!field.required}
                  hint={field.help ?? undefined}
                >
                  <Input
                    id={`cred-${field.key}`}
                    type={field.secret ? 'password' : 'text'}
                    autoComplete="off"
                    spellCheck={false}
                    disabled={!canManage}
                    className="font-mono text-[12.5px]"
                    placeholder={field.set ? (field.secret ? '•••••••• saved — type to replace' : field.value ?? 'Saved') : field.placeholder ?? ''}
                    value={credentials[field.key] ?? ''}
                    onChange={(e) => setCredentials((all) => ({ ...all, [field.key]: e.target.value }))}
                  />
                </Field>
              ))}
              {typingKeys && canManage && (
                <Field
                  label="Your FluxPay password"
                  htmlFor="step-up-password"
                  hint="Required to save gateway keys, so a stolen session can't swap them for someone else's."
                >
                  <Input
                    id="step-up-password"
                    type="password"
                    autoComplete="current-password"
                    value={currentPassword}
                    onChange={(e) => setCurrentPassword(e.target.value)}
                  />
                </Field>
              )}
              {typingKeys && canManage && mfaOn && (
                <Field label="Authentication code" htmlFor="step-up-otp" hint="From your authenticator app, or a recovery code.">
                  <Input id="step-up-otp" inputMode="numeric" autoComplete="one-time-code" maxLength={20} value={otp} onChange={(e) => setOtp(e.target.value)} />
                </Field>
              )}
            </div>
            {c.configured && canManage && c.credentialSource === 'MERCHANT' && !removing && (
              <button
                onClick={() => setRemoving(true)}
                className="mt-4 inline-flex items-center gap-1.5 text-[13px] font-medium text-bad-text hover:underline"
              >
                <Trash2 className="h-3.5 w-3.5" /> Remove credentials
              </button>
            )}
            {c.configured && canManage && c.credentialSource === 'MERCHANT' && removing && (
              <form
                className="mt-4 space-y-3 rounded-xl p-4 ring-1 ring-inset ring-bad/25"
                onSubmit={(e) => {
                  e.preventDefault();
                  if (removePassword && (!mfaOn || removeOtp.trim()) && !remove.isPending) remove.mutate();
                }}
              >
                <Callout tone="bad" title={`Remove ${c.displayName} credentials?`}>
                  FluxPay stops routing payments to this gateway. Existing payments and refunds are not affected. Your team's admins get an email.
                </Callout>
                <Field label="Your FluxPay password" htmlFor="remove-password">
                  <Input id="remove-password" type="password" autoComplete="current-password" value={removePassword} onChange={(e) => setRemovePassword(e.target.value)} autoFocus />
                </Field>
                {mfaOn && (
                  <Field label="Authentication code" htmlFor="remove-otp">
                    <Input id="remove-otp" inputMode="numeric" autoComplete="one-time-code" maxLength={20} value={removeOtp} onChange={(e) => setRemoveOtp(e.target.value)} />
                  </Field>
                )}
                <div className="flex justify-end gap-2">
                  <Button type="button" variant="ghost" size="sm" onClick={() => { setRemoving(false); setRemovePassword(''); setRemoveOtp(''); }}>
                    Cancel
                  </Button>
                  <Button type="submit" variant="danger" size="sm" loading={remove.isPending} disabled={!removePassword || (mfaOn && !removeOtp.trim())}>
                    Remove credentials
                  </Button>
                </div>
              </form>
            )}
          </section>

          <section className="space-y-4 border-t border-line pt-6">
            <h3 className="text-[14px] font-semibold">Routing</h3>
            {c.modeFromCredentials ? (
              <p className="text-[13px] text-ink-3">
                Mode follows your keys: <ModeBadge mode={c.mode} />
              </p>
            ) : (
              <Field label="Mode" hint="Use test mode with sandbox credentials. Live mode moves real money.">
                <SegmentedControl
                  layoutId={`mode-${c.code}`}
                  value={mode}
                  onChange={setMode}
                  options={[
                    { value: 'TEST', label: 'Test' },
                    { value: 'LIVE', label: 'Live' },
                  ]}
                />
              </Field>
            )}
            <div className="grid grid-cols-2 gap-3">
              <Field label="Priority" htmlFor="priority" hint="Lower runs first in priority routing." error={priorityValid ? undefined : 'Enter 1 – 100'}>
                <Input id="priority" inputMode="numeric" value={priority} onChange={(e) => setPriority(e.target.value)} disabled={!canManage} />
              </Field>
              <Field label="Weight" htmlFor="weight" hint="Share of traffic in weighted routing." error={weightValid ? undefined : 'Enter 0 – 100'}>
                <Input id="weight" inputMode="numeric" value={weight} onChange={(e) => setWeight(e.target.value)} disabled={!canManage} />
              </Field>
            </div>
          </section>

          {c.webhookUrl && (
            <section className="space-y-3 border-t border-line pt-6">
              <h3 className="flex items-center gap-2 text-[14px] font-semibold">
                <Webhook className="h-4 w-4 text-ink-3" /> Gateway webhooks
              </h3>
              <p className="text-[12.5px] leading-relaxed text-ink-3">
                Add this URL in your {c.displayName} dashboard so status changes reach FluxPay instantly. FluxPay also polls the gateway, so payments complete even if a webhook is missed.
              </p>
              <CopyField value={c.webhookUrl} />
              <div className="flex flex-wrap items-center gap-2 text-[12.5px]">
                {c.webhookSigningConfigured ? (
                  <Badge tone="good" icon={<ShieldCheck />}>
                    Signature verification on
                  </Badge>
                ) : (
                  <Badge tone="warn">Add the webhook signing secret above to verify signatures</Badge>
                )}
              </div>
              {c.webhookEvents.length > 0 && (
                <div>
                  <div className="mb-1.5 text-[12.5px] text-ink-3">Subscribe to these events:</div>
                  <div className="flex flex-wrap gap-1.5">
                    {c.webhookEvents.map((e) => (
                      <span key={e} className="rounded-md bg-surface-3 px-1.5 py-0.5 font-mono text-[11.5px] text-ink-2">
                        {e}
                      </span>
                    ))}
                  </div>
                </div>
              )}
            </section>
          )}

          <section className="space-y-3 border-t border-line pt-6">
            <h3 className="flex items-center gap-2 text-[14px] font-semibold">
              <PlugZap className="h-4 w-4 text-ink-3" /> Capabilities
            </h3>
            <div className="text-[12.5px] text-ink-3">Currencies</div>
            <div className="flex flex-wrap gap-1.5">
              {c.currencies.map((cur) => (
                <span key={cur} className="rounded-md bg-surface-3 px-1.5 py-0.5 font-mono text-[11.5px] text-ink-2">
                  {cur}
                </span>
              ))}
            </div>
            <div className="text-[12.5px] text-ink-3">Payment methods</div>
            <div className="flex flex-wrap gap-1.5">
              {c.methods.map((m) => (
                <span key={m} className="rounded-md bg-surface-3 px-1.5 py-0.5 text-[11.5px] text-ink-2">
                  {methodLabel(m)}
                </span>
              ))}
            </div>
            {c.requiredCustomerFields.length > 0 && <p className="text-[12.5px] text-ink-3">Needs customer {c.requiredCustomerFields.join(', ').toLowerCase()} on every payment.</p>}
            {c.docsUrl && (
              <a href={c.docsUrl} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1.5 text-[13px] font-medium text-accent-text hover:underline">
                <BookOpen className="h-3.5 w-3.5" /> {c.displayName} documentation <ExternalLink className="h-3 w-3" />
              </a>
            )}
            {c.updatedAt && <p className="text-[12px] text-ink-3">Last changed {formatDateTime(c.updatedAt)}</p>}
          </section>
        </div>
      )}
    </Drawer>
  );
}

function StatusTile({ label, value, icon }: { label: string; value: string; icon: React.ReactNode }) {
  return (
    <div className="rounded-xl bg-surface-2 p-3.5 ring-1 ring-inset ring-line">
      <div className="text-[12px] text-ink-3">{label}</div>
      <div className="mt-1 flex items-center gap-1.5 text-[13.5px] font-medium">
        {icon}
        {value}
      </div>
    </div>
  );
}
