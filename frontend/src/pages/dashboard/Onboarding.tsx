import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import clsx from 'clsx';
import { motion } from 'framer-motion';
import { ArrowRight, Check, CreditCard, KeyRound, PlugZap, Webhook, X } from 'lucide-react';
import { api } from '../../lib/api';
import { PERMISSIONS } from '../../lib/meta';
import { useAuth, useSession } from '../../app/auth';
import { Card } from '../../components/ui/Card';

interface Step {
  key: string;
  title: string;
  description: string;
  to: string;
  cta: string;
  icon: typeof PlugZap;
  done: boolean;
}

/** Getting-started checklist, computed from the merchant's real configuration. Hidden once complete or dismissed. */
export function Onboarding() {
  const session = useSession();
  const { can } = useAuth();
  const storageKey = `fluxpay.onboarding.dismissed.${session.merchant.id}`;
  const [dismissed, setDismissed] = useState(() => {
    try {
      return localStorage.getItem(storageKey) === '1';
    } catch {
      return false;
    }
  });

  const connectors = useQuery({ queryKey: ['connectors'], queryFn: api.connectors.list, enabled: can(PERMISSIONS.connectorsRead) && !dismissed });
  const keys = useQuery({ queryKey: ['api-keys'], queryFn: api.apiKeys.list, enabled: can(PERMISSIONS.developersManage) && !dismissed });
  const hooks = useQuery({ queryKey: ['webhook-endpoints'], queryFn: api.webhooks.list, enabled: can(PERMISSIONS.eventsRead) && !dismissed });
  const payments = useQuery({ queryKey: ['payments', 'any'], queryFn: () => api.payments.list({ size: 1 }), enabled: can(PERMISSIONS.paymentsRead) && !dismissed });

  if (dismissed) return null;

  const steps: Step[] = [];
  if (can(PERMISSIONS.connectorsRead) && connectors.data) {
    steps.push({
      key: 'connector',
      title: 'Connect a payment gateway',
      description: 'Add your Stripe, Razorpay, Cashfree, PayU or Adyen credentials. Test keys are fine to start.',
      to: '/connectors',
      cta: 'Connect',
      icon: PlugZap,
      done: connectors.data.some((c) => c.configured && c.enabled && c.usable),
    });
  }
  if (can(PERMISSIONS.developersManage) && keys.data) {
    steps.push({
      key: 'key',
      title: 'Create an API key',
      description: 'Your servers use it to create payments and refunds.',
      to: '/developers/api-keys',
      cta: 'Create key',
      icon: KeyRound,
      done: keys.data.some((k) => k.status === 'ACTIVE'),
    });
  }
  if (can(PERMISSIONS.eventsRead) && hooks.data) {
    steps.push({
      key: 'webhook',
      title: 'Add a webhook endpoint',
      description: 'Get a signed notification whenever a payment or refund changes.',
      to: '/developers/webhooks',
      cta: 'Add endpoint',
      icon: Webhook,
      done: hooks.data.length > 0,
    });
  }
  if (can(PERMISSIONS.paymentsRead) && payments.data) {
    steps.push({
      key: 'payment',
      title: 'Take your first payment',
      description: 'Create a payment link from the dashboard or call POST /api/v1/payments.',
      to: can(PERMISSIONS.paymentsWrite) ? '/payments?new=1' : '/payments',
      cta: 'Create payment',
      icon: CreditCard,
      done: payments.data.totalItems > 0,
    });
  }

  if (steps.length === 0) return null;
  const completed = steps.filter((s) => s.done).length;
  if (completed === steps.length) return null;

  const dismiss = () => {
    try {
      localStorage.setItem(storageKey, '1');
    } catch {
      /* ignore */
    }
    setDismissed(true);
  };

  return (
    <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.4, ease: [0.16, 1, 0.3, 1] }} className="mb-6">
      <Card className="relative overflow-hidden">
        <div
          className="pointer-events-none absolute -right-24 -top-24 h-64 w-64 rounded-full opacity-50 blur-3xl"
          style={{ background: 'radial-gradient(circle, rgb(var(--accent) / 0.35), transparent 70%)' }}
          aria-hidden="true"
        />
        <div className="relative flex flex-wrap items-center justify-between gap-4 px-5 pt-5">
          <div>
            <h2 className="text-[15px] font-semibold">Get set up</h2>
            <p className="mt-0.5 text-[13px] text-ink-3">
              {completed} of {steps.length} done. Finish these to start routing real payments.
            </p>
          </div>
          <div className="flex items-center gap-3">
            <div className="h-1.5 w-40 overflow-hidden rounded-full bg-surface-3" role="progressbar" aria-valuemin={0} aria-valuemax={steps.length} aria-valuenow={completed}>
              <motion.div className="h-full rounded-full bg-accent" initial={{ width: 0 }} animate={{ width: `${(completed / steps.length) * 100}%` }} transition={{ duration: 0.8, ease: [0.16, 1, 0.3, 1] }} />
            </div>
            <button onClick={dismiss} className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-ink-3 hover:bg-surface-3 hover:text-ink" aria-label="Hide setup guide">
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>
        <div className="relative grid gap-3 p-5 sm:grid-cols-2 xl:grid-cols-4">
          {steps.map((step, i) => {
            const Icon = step.icon;
            return (
              <motion.div
                key={step.key}
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                transition={{ delay: 0.08 * i, duration: 0.35 }}
                className={clsx('flex flex-col rounded-xl p-4 ring-1 ring-inset transition-colors', step.done ? 'bg-surface-2 ring-line' : 'bg-surface ring-line hover:ring-accent/40')}
              >
                <div className="flex items-center justify-between">
                  <span className={clsx('flex h-8 w-8 items-center justify-center rounded-lg', step.done ? 'bg-good/15 text-good-text' : 'bg-accent/10 text-accent-text')}>
                    {step.done ? <Check className="h-4 w-4" strokeWidth={3} /> : <Icon className="h-4 w-4" />}
                  </span>
                  <span className="text-[11.5px] font-medium text-ink-3">Step {i + 1}</span>
                </div>
                <div className={clsx('mt-3 text-[13.5px] font-semibold', step.done && 'text-ink-3 line-through decoration-ink-3/40')}>{step.title}</div>
                <p className="mt-1 flex-1 text-[12.5px] leading-relaxed text-ink-3">{step.description}</p>
                {!step.done && (
                  <Link to={step.to} className="mt-3 inline-flex items-center gap-1 text-[13px] font-medium text-accent-text hover:gap-1.5 hover:underline">
                    {step.cta} <ArrowRight className="h-3.5 w-3.5 transition-all" />
                  </Link>
                )}
              </motion.div>
            );
          })}
        </div>
      </Card>
    </motion.div>
  );
}
