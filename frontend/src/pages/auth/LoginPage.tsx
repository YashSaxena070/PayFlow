import { useState, type FormEvent } from 'react';
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ArrowRight, Eye, EyeOff, Lock, Mail, ShieldCheck } from 'lucide-react';
import { api, isApiError } from '../../lib/api';
import { useAuth } from '../../app/auth';
import { Button } from '../../components/ui/Button';
import { Field, Input } from '../../components/ui/Form';
import { Callout, errorMessage } from '../../components/ui/Feedback';
import { AuthLayout, safeNext } from './AuthLayout';

export default function LoginPage() {
  const { status, login } = useAuth();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const next = safeNext(params.get('next'));
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  // Shown once the API says this account uses two-factor authentication.
  const [needsCode, setNeedsCode] = useState(false);
  const [otp, setOtp] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const config = useQuery({ queryKey: ['public-config'], queryFn: api.auth.config, staleTime: Infinity, retry: 1 });

  if (status === 'authenticated') return <Navigate to={next} replace />;

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await login(email.trim(), password, needsCode ? otp.trim() : undefined);
      navigate(next, { replace: true });
    } catch (e) {
      if (isApiError(e, 'MFA_REQUIRED')) {
        setNeedsCode(true);
        setError(null);
      } else {
        if (isApiError(e, 'MFA_INVALID')) setOtp('');
        setError(errorMessage(e));
      }
      setSubmitting(false);
    }
  };

  return (
    <AuthLayout
      title="Sign in to FluxPay"
      subtitle="Welcome back. Use the email and password for your FluxPay account."
      footer={
        config.data?.signupEnabled ? (
          <>
            New to FluxPay?{' '}
            <Link to="/register" className="font-medium text-accent-text hover:underline">
              Create an account
            </Link>
          </>
        ) : (
          <>Need access? Ask an admin on your team to invite you.</>
        )
      }
    >
      <form onSubmit={submit} className="space-y-4" noValidate>
        {error && <Callout tone="bad">{error}</Callout>}
        <Field label="Email" htmlFor="email">
          <Input id="email" type="email" readOnly={needsCode} autoComplete="username" required leading={<Mail />} value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@company.com" autoFocus />
        </Field>
        <Field label="Password" htmlFor="password">
          <Input
            id="password"
            type={showPassword ? 'text' : 'password'}
            autoComplete="current-password"
            required
            leading={<Lock />}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            trailing={
              <button type="button" onClick={() => setShowPassword((v) => !v)} className="inline-flex h-7 w-7 items-center justify-center rounded-md hover:bg-surface-3" aria-label={showPassword ? 'Hide password' : 'Show password'}>
                {showPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
              </button>
            }
          />
        </Field>
        {needsCode && (
          <Field label="Authentication code" htmlFor="otp" hint="The 6-digit code from your authenticator app, or one of your recovery codes.">
            <Input
              id="otp"
              inputMode="numeric"
              autoComplete="one-time-code"
              required
              leading={<ShieldCheck />}
              value={otp}
              onChange={(e) => setOtp(e.target.value)}
              placeholder="123 456"
              maxLength={20}
              autoFocus
            />
          </Field>
        )}
        <Button type="submit" variant="primary" size="lg" className="w-full" loading={submitting} disabled={!email || !password || (needsCode && !otp.trim())} iconRight={!submitting ? <ArrowRight className="h-4 w-4" /> : undefined}>
          Sign in
        </Button>
      </form>
    </AuthLayout>
  );
}
