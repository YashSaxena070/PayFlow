import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { ArrowLeftRight, Building2, Eye, EyeOff, KeyRound, UserRound } from 'lucide-react';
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

      <ChangePassword email={session.user.email} />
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
