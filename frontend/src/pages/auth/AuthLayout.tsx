import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { motion } from 'framer-motion';
import { CircleCheck } from 'lucide-react';
import { Logo } from '../../components/ui/Brand';
import { FlowDiagram } from '../../components/marketing/FlowDiagram';

const POINTS = [
  'One API for Stripe, Razorpay, Cashfree, PayU and Adyen',
  'Automatic failover when a gateway degrades',
  'Signed webhooks, reconciliation and a full audit trail',
];

export function AuthLayout({ title, subtitle, children, footer }: { title: string; subtitle?: ReactNode; children: ReactNode; footer?: ReactNode }) {
  return (
    <div className="grid min-h-screen bg-bg lg:grid-cols-[minmax(440px,1fr)_1.1fr]">
      <div className="flex flex-col px-6 py-8 sm:px-12">
        <Link to="/" className="inline-flex w-fit rounded-lg" aria-label="FluxPay home">
          <Logo />
        </Link>
        <div className="flex flex-1 items-center justify-center py-10">
          <motion.div initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.45, ease: [0.16, 1, 0.3, 1] }} className="w-full max-w-[380px]">
            <h1 className="text-[26px] font-semibold tracking-[-0.025em] text-ink">{title}</h1>
            {subtitle && <p className="mt-2 text-[14.5px] leading-relaxed text-ink-3">{subtitle}</p>}
            <div className="mt-8">{children}</div>
            {footer && <div className="mt-8 text-[13.5px] text-ink-3">{footer}</div>}
          </motion.div>
        </div>
        <p className="text-[12px] text-ink-3">© {new Date().getFullYear()} FluxPay</p>
      </div>

      <div className="relative hidden overflow-hidden border-l border-line bg-surface lg:block">
        <div className="bg-grid mask-radial absolute inset-0 opacity-60" aria-hidden="true" />
        <div
          className="absolute -right-40 -top-40 h-[520px] w-[520px] rounded-full opacity-40 blur-3xl"
          style={{ background: 'radial-gradient(circle, rgb(124 108 255 / 0.55), transparent 65%)' }}
          aria-hidden="true"
        />
        <div className="relative flex h-full flex-col justify-center px-12 py-16 xl:px-20">
          <motion.div initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: 0.15, duration: 0.6, ease: [0.16, 1, 0.3, 1] }}>
            <span className="inline-flex items-center gap-2 rounded-full bg-accent/10 px-3 py-1 text-[12px] font-medium text-accent-text ring-1 ring-inset ring-accent/20">
              Payment orchestration
            </span>
            <h2 className="mt-4 max-w-md text-[30px] font-semibold leading-[1.15] tracking-[-0.03em] text-ink text-balance">
              Every payment, on the gateway most likely to approve it.
            </h2>
            <ul className="mt-6 space-y-2.5">
              {POINTS.map((point, i) => (
                <motion.li
                  key={point}
                  initial={{ opacity: 0, x: -8 }}
                  animate={{ opacity: 1, x: 0 }}
                  transition={{ delay: 0.35 + i * 0.08 }}
                  className="flex items-center gap-2.5 text-[14px] text-ink-2"
                >
                  <CircleCheck className="h-4 w-4 shrink-0 text-accent-text" />
                  {point}
                </motion.li>
              ))}
            </ul>
          </motion.div>
          <motion.div initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} transition={{ delay: 0.3, duration: 0.7, ease: [0.16, 1, 0.3, 1] }} className="mt-10">
            <FlowDiagram className="mx-auto max-w-[620px]" />
          </motion.div>
        </div>
      </div>
    </div>
  );
}

/** Only allow same-site relative paths as post-login destinations. */
export function safeNext(next: string | null): string {
  if (!next || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\')) return '/dashboard';
  return next;
}
