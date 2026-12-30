import { useEffect, useMemo, useState } from 'react';
import QRCode from 'qrcode';
import { useNavigate } from 'react-router-dom';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { ArrowLeftRight, Building2, Copy, Eye, EyeOff, KeyRound, ShieldCheck, UserRound } from 'lucide-react';
import { api } from '../../lib/api';
import { formatDateTime, initials } from '../../lib/format';
import { MIN_PASSWORD, passwordStrength } from '../../lib/account';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { Card, CardHeader } from '../../components/ui/Card';
import { Button } from '../../components/ui/Button';
import { Field, Input } from '../../components/ui/Form';
import { Badge } from '../../components/ui/Badge';
import { DescriptionList } from '../../components/ui/Data';
import { Callout, errorMessage } from '../../components/ui/Feedback';

export default function SecurityPage() {
  const { session, switchMerchant } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [switching, setSwitching] = useState<string | null>(null);
  if (!session) return null;

  return (
    <div className="grid items-start gap-6 lg:grid-cols-2">
      <div className="space-y-6">
        <Card>
          <CardHeader title="Profile" icon={<UserRound />} />
          <div className="flex items-center gap-4 px-5 pt-5">
            <div className="flex h-12 w-12 items-center justify-center rounded-full bg-accent/10 text-[15px] font-semibold text-accent-text">{initials(session.user.fullName || session.user.email)}</div>
            <div className="min-w-0">
              <div className="truncate text-[15px] font-semibold">{session.user.fullName}</div>
              <div className="truncate text-[13px] text-ink-3">{session.user.email}</div>
            </div>
          </div>
          <div className="p-5">
            <DescriptionList
              columns={2}
              items={[
                { label: 'Role here', value: session.role.charAt(0) + session.role.slice(1).toLowerCase() },
                { label: 'Last sign-in', value: session.user.lastLoginAt ? formatDateTime(session.user.lastLoginAt) : '—' },
              ]}
            />
          </div>
        </Card>

        <Card>
          <CardHeader title="Businesses" description="Accounts you belong to. Switching changes the data you see." icon={<Building2 />} />
          <ul className="divide-y divide-line">
            {session.memberships.map((m) => {
              const current = m.merchantId === session.merchant.id;
              return (
                <li key={m.merchantId} className="flex items-center gap-3 px-5 py-3.5">
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span className="truncate text-[13.5px] font-medium">{m.merchantName}</span>
                      {current && <Badge tone="accent">Current</Badge>}
                    </div>
                    <div className="text-[12.5px] text-ink-3">{m.role.charAt(0) + m.role.slice(1).toLowerCase()}</div>
                  </div>
                  {!current && (
                    <Button
                      size="sm"
                      icon={<ArrowLeftRight className="h-3.5 w-3.5" />}
                      loading={switching === m.merchantId}
                      onClick={async () => {
                        setSwitching(m.merchantId);
                        try {
                          await switchMerchant(m.merchantId);
                          toast.success(`Switched to ${m.merchantName}`);
                          navigate('/dashboard');
                        } catch (e) {
                          toast.error(e, 'Could not switch business');
                        } finally {
                          setSwitching(null);
                        }
                      }}
                    >
                      Switch
                    </Button>
                  )}
                </li>
              );
            })}
          </ul>
        </Card>
      </div>

      <div className="space-y-6">
        <TwoFactor email={session.user.email} enabled={session.user.mfaEnabled} />
        <ChangePassword email={session.user.email} />
      </div>
    </div>
  );
}

function ChangePassword({ email }: { email: string }) {
  const { changePassword } = useAuth();
  const toast = useToast();
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirmNext, setConfirmNext] = useState('');
  const [show, setShow] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const strength = useMemo(() => passwordStrength(next), [next]);

  const mismatch = confirmNext.length > 0 && confirmNext !== next;
  const sameAsCurrent = next.length > 0 && next === current;
  const valid = current.length > 0 && next.length >= MIN_PASSWORD && next === confirmNext && !sameAsCurrent;

  const submit = async () => {
    setError(null);
    setPending(true);
    try {
      await changePassword(current, next);
      setCurrent('');
      setNext('');
      setConfirmNext('');
      toast.success('Password changed', 'Use the new password next time you sign in.');
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setPending(false);
    }
  };

  const toggle = (
    <button type="button" onClick={() => setShow((v) => !v)} className="inline-flex h-7 w-7 items-center justify-center rounded-md hover:bg-surface-3" aria-label={show ? 'Hide passwords' : 'Show passwords'}>
      {show ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
    </button>
  );

  return (
    <Card>
      <CardHeader title="Change password" description={`At least ${MIN_PASSWORD} characters. Long passphrases beat complex short ones.`} icon={<KeyRound />} />
      <form
        className="space-y-4 p-5"
        onSubmit={(e) => {
          e.preventDefault();
          if (valid && !pending) void submit();
        }}
      >
        <input type="text" name="username" autoComplete="username" value={email} readOnly hidden />
        {error && <Callout tone="bad">{error}</Callout>}
        <Field label="Current password" htmlFor="pw-current">
          <Input id="pw-current" type={show ? 'text' : 'password'} autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} maxLength={128} trailing={toggle} />
        </Field>
        <Field label="New password" htmlFor="pw-new" error={sameAsCurrent ? 'Choose a password you haven’t used here.' : undefined}>
          <Input id="pw-new" type={show ? 'text' : 'password'} autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} maxLength={128} />
          <div className="mt-2 flex items-center gap-3" aria-live="polite">
            <div className="flex flex-1 gap-1">
              {[1, 2, 3, 4].map((step) => (
                <div key={step} className="h-1 flex-1 overflow-hidden rounded-full bg-surface-3">
                  <motion.div
                    className={clsx('h-full rounded-full', strength.score <= 1 ? 'bg-bad' : strength.score === 2 ? 'bg-warn' : 'bg-good')}
                    initial={false}
                    animate={{ width: strength.score >= step ? '100%' : '0%' }}
                    transition={{ duration: 0.25 }}
                  />
                </div>
              ))}
            </div>
            <span className="w-40 shrink-0 text-right text-[12px] text-ink-3">{strength.label}</span>
          </div>
        </Field>
        <Field label="Confirm new password" htmlFor="pw-confirm" error={mismatch ? 'The passwords don’t match.' : undefined}>
          <Input id="pw-confirm" type={show ? 'text' : 'password'} autoComplete="new-password" value={confirmNext} onChange={(e) => setConfirmNext(e.target.value)} maxLength={128} invalid={mismatch} />
        </Field>
        <div className="flex justify-end pt-1">
          <Button type="submit" variant="primary" loading={pending} disabled={!valid}>
            Update password
          </Button>
        </div>
      </form>
    </Card>
  );
}

type TwoFactorStep =
  | { kind: 'idle' }
  | { kind: 'password' }
  | { kind: 'scan'; secret: string; uri: string; qr: string | null }
  | { kind: 'codes'; codes: string[] }
  | { kind: 'disable' };

function TwoFactor({ email, enabled }: { email: string; enabled: boolean }) {
  const { reload } = useAuth();
  const toast = useToast();
  const [step, setStep] = useState<TwoFactorStep>({ kind: 'idle' });
  const [password, setPassword] = useState('');
  const [code, setCode] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const scanUri = step.kind === 'scan' ? step.uri : null;
  useEffect(() => {
    if (!scanUri) return;
    let live = true;
    QRCode.toDataURL(scanUri, { margin: 1, width: 200, errorCorrectionLevel: 'M' })
      .then((qr) => live && setStep((s) => (s.kind === 'scan' && s.uri === scanUri ? { ...s, qr } : s)))
      .catch(() => undefined);
    return () => {
      live = false;
    };
  }, [scanUri]);

  const reset = () => {
    setStep({ kind: 'idle' });
    setPassword('');
    setCode('');
    setError(null);
  };

  const run = async (action: () => Promise<void>) => {
    setError(null);
    setPending(true);
    try {
      await action();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setPending(false);
    }
  };

  const startSetup = () =>
    run(async () => {
      const setup = await api.auth.mfaSetup(password);
      setPassword('');
      setStep({ kind: 'scan', secret: setup.secret, uri: setup.otpauthUri, qr: null });
    });

  const confirmSetup = () =>
    run(async () => {
      const { recoveryCodes } = await api.auth.mfaEnable(code.trim());
      setCode('');
      setStep({ kind: 'codes', codes: recoveryCodes });
      await reload();
      toast.success('Two-factor authentication is on');
    });

  const disable = () =>
    run(async () => {
      await api.auth.mfaDisable(password, code.trim());
      reset();
      await reload();
      toast.success('Two-factor authentication is off');
    });

  const copy = async (text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      toast.success('Copied');
    } catch {
      toast.error('Could not copy. Select the text and copy it yourself.');
    }
  };

  return (
    <Card>
      <CardHeader
        title="Two-factor authentication"
        description="Ask for a code from an authenticator app when you sign in and when gateway keys change."
        icon={<ShieldCheck />}
        actions={<Badge tone={enabled ? 'good' : 'neutral'}>{enabled ? 'On' : 'Off'}</Badge>}
      />
      <div className="space-y-4 p-5">
        {error && <Callout tone="bad">{error}</Callout>}

        {step.kind === 'idle' && (
          <div className="flex items-center justify-between gap-4">
            <p className="text-[13px] text-ink-3">
              {enabled
                ? 'Your account asks for a code from your authenticator app.'
                : 'Works with Google Authenticator, 1Password, Authy and other TOTP apps.'}
            </p>
            {enabled ? (
              <Button variant="danger-ghost" onClick={() => setStep({ kind: 'disable' })}>
                Turn off
              </Button>
            ) : (
              <Button variant="primary" onClick={() => setStep({ kind: 'password' })}>
                Set up
              </Button>
            )}
          </div>
        )}

        {step.kind === 'password' && (
          <form
            className="space-y-4"
            onSubmit={(e) => {
              e.preventDefault();
              if (password && !pending) void startSetup();
            }}
          >
            <input type="text" name="username" autoComplete="username" value={email} readOnly hidden />
            <Field label="Your password" htmlFor="mfa-password">
              <Input id="mfa-password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} maxLength={128} autoFocus />
            </Field>
            <div className="flex justify-end gap-2">
              <Button variant="ghost" onClick={reset}>Cancel</Button>
              <Button type="submit" variant="primary" loading={pending} disabled={!password}>Continue</Button>
            </div>
          </form>
        )}

        {step.kind === 'scan' && (
          <form
            className="space-y-4"
            onSubmit={(e) => {
              e.preventDefault();
              if (code.trim() && !pending) void confirmSetup();
            }}
          >
            <p className="text-[13px] text-ink-2">Scan this with your authenticator app, then type the 6-digit code it shows.</p>
            <div className="flex flex-col items-center gap-3 sm:flex-row sm:items-start">
              <div className="flex h-[200px] w-[200px] shrink-0 items-center justify-center rounded-xl bg-white p-2 ring-1 ring-line">
                {step.qr ? <img src={step.qr} alt="QR code for your authenticator app" width={184} height={184} /> : <span className="text-[12px] text-ink-3">Loading…</span>}
              </div>
              <div className="min-w-0 space-y-1 text-[12.5px] text-ink-3">
                <div>Can't scan? Enter this key:</div>
                <div className="flex items-center gap-2">
                  <code className="break-all font-mono text-[12.5px] text-ink">{step.secret.replace(/(.{4})/g, '$1 ').trim()}</code>
                  <button type="button" onClick={() => void copy(step.secret)} className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-md hover:bg-surface-3" aria-label="Copy key">
                    <Copy className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            </div>
            <Field label="Code from the app" htmlFor="mfa-code">
              <Input id="mfa-code" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} maxLength={10} placeholder="123456" autoFocus />
            </Field>
            <div className="flex justify-end gap-2">
              <Button variant="ghost" onClick={reset}>Cancel</Button>
              <Button type="submit" variant="primary" loading={pending} disabled={!code.trim()}>Turn on</Button>
            </div>
          </form>
        )}

        {step.kind === 'codes' && (
          <div className="space-y-4">
            <Callout tone="warn" title="Save your recovery codes">
              Each code works once, if you lose your phone. They won't be shown again.
            </Callout>
            <ul className="grid grid-cols-2 gap-2 rounded-xl bg-surface-2 p-4 font-mono text-[13px]">
              {step.codes.map((c) => (
                <li key={c}>{c}</li>
              ))}
            </ul>
            <div className="flex justify-end gap-2">
              <Button icon={<Copy className="h-3.5 w-3.5" />} onClick={() => void copy(step.codes.join('\n'))}>Copy codes</Button>
              <Button variant="primary" onClick={reset}>I've saved them</Button>
            </div>
          </div>
        )}

        {step.kind === 'disable' && (
          <form
            className="space-y-4"
            onSubmit={(e) => {
              e.preventDefault();
              if (password && code.trim() && !pending) void disable();
            }}
          >
            <input type="text" name="username" autoComplete="username" value={email} readOnly hidden />
            <Field label="Your password" htmlFor="mfa-off-password">
              <Input id="mfa-off-password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} maxLength={128} autoFocus />
            </Field>
            <Field label="Authentication code" htmlFor="mfa-off-code" hint="From your app, or a recovery code.">
              <Input id="mfa-off-code" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} maxLength={20} />
            </Field>
            <div className="flex justify-end gap-2">
              <Button variant="ghost" onClick={reset}>Cancel</Button>
              <Button type="submit" variant="danger" loading={pending} disabled={!password || !code.trim()}>Turn off</Button>
            </div>
          </form>
        )}
      </div>
    </Card>
  );
}
