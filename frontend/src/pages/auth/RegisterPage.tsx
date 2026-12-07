import { useMemo, useState, type FormEvent } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { ArrowRight, Building2, Eye, EyeOff, Mail, User } from 'lucide-react';
import { api } from '../../lib/api';
import { useAuth } from '../../app/auth';
import { Button } from '../../components/ui/Button';
import { Field, Input, Select } from '../../components/ui/Form';
import { Callout, Spinner, errorMessage } from '../../components/ui/Feedback';
import { AuthLayout } from './AuthLayout';
import { COUNTRIES, MIN_PASSWORD, passwordStrength } from '../../lib/account';

export default function RegisterPage() {
  const { status, register } = useAuth();
  const navigate = useNavigate();
  const config = useQuery({ queryKey: ['public-config'], queryFn: api.auth.config, staleTime: Infinity, retry: 1 });
  const [form, setForm] = useState({ businessName: '', fullName: '', email: '', password: '', countryCode: 'IN' });
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const strength = useMemo(() => passwordStrength(form.password), [form.password]);

  if (status === 'authenticated') return <Navigate to="/dashboard" replace />;
  if (config.isLoading) {
    return (
      <div className="flex min-h-screen items-center justify-center text-ink-3">
        <Spinner className="h-5 w-5" />
      </div>
    );
  }
  if (config.data && !config.data.signupEnabled) {
    return (
      <AuthLayout title="Sign-ups are closed" subtitle="This FluxPay installation only accepts accounts created by an admin.">
        <Link to="/login" className="font-medium text-accent-text hover:underline">
          Back to sign in
        </Link>
      </AuthLayout>
    );
  }

  const set = (key: keyof typeof form) => (event: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => setForm((f) => ({ ...f, [key]: event.target.value }));

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    if (form.password.length < MIN_PASSWORD) {
      setError(`Choose a password with at least ${MIN_PASSWORD} characters.`);
      return;
    }
    setSubmitting(true);
    try {
      await register({
        businessName: form.businessName.trim(),
        fullName: form.fullName.trim(),
        email: form.email.trim(),
        password: form.password,
        countryCode: form.countryCode || undefined,
      });
      navigate('/dashboard', { replace: true });
    } catch (e) {
      setError(errorMessage(e));
      setSubmitting(false);
    }
  };

  const valid = form.businessName.trim() && form.fullName.trim() && form.email.trim() && form.password.length >= MIN_PASSWORD;

  return (
    <AuthLayout
      title="Create your FluxPay account"
      subtitle="Set up your business, connect your gateways and take your first payment in minutes."
      footer={
        <>
          Already have an account?{' '}
          <Link to="/login" className="font-medium text-accent-text hover:underline">
            Sign in
          </Link>
        </>
      }
    >
      <form onSubmit={submit} className="space-y-4" noValidate>
        {error && <Callout tone="bad">{error}</Callout>}
        <Field label="Business name" htmlFor="business">
          <Input id="business" leading={<Building2 />} value={form.businessName} onChange={set('businessName')} placeholder="Acme Inc." autoComplete="organization" autoFocus maxLength={120} />
        </Field>
        <Field label="Your name" htmlFor="name">
          <Input id="name" leading={<User />} value={form.fullName} onChange={set('fullName')} placeholder="Asha Rao" autoComplete="name" maxLength={150} />
        </Field>
        <Field label="Work email" htmlFor="email">
          <Input id="email" type="email" leading={<Mail />} value={form.email} onChange={set('email')} placeholder="you@company.com" autoComplete="email" />
        </Field>
        <Field label="Password" htmlFor="password">
          <Input
            id="password"
            type={showPassword ? 'text' : 'password'}
            value={form.password}
            onChange={set('password')}
            autoComplete="new-password"
            maxLength={128}
            trailing={
              <button type="button" onClick={() => setShowPassword((v) => !v)} className="inline-flex h-7 w-7 items-center justify-center rounded-md hover:bg-surface-3" aria-label={showPassword ? 'Hide password' : 'Show password'}>
                {showPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
              </button>
            }
          />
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
        <Field label="Country" htmlFor="country" optional>
          <Select id="country" value={form.countryCode} onChange={set('countryCode')}>
            {COUNTRIES.map(([code, name]) => (
              <option key={code} value={code}>
                {name}
              </option>
            ))}
          </Select>
        </Field>
        <Button type="submit" variant="primary" size="lg" className="w-full" loading={submitting} disabled={!valid} iconRight={!submitting ? <ArrowRight className="h-4 w-4" /> : undefined}>
          Create account
        </Button>
      </form>
    </AuthLayout>
  );
}
