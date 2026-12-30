import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { motion, useReducedMotion } from 'framer-motion';
import {
  ArrowRight,
  BookOpen,
  GitBranch,
  KeyRound,
  LayoutTemplate,
  Moon,
  RefreshCcwDot,
  Scale,
  ShieldCheck,
  Sun,
  Webhook,
  Zap,
  type LucideIcon,
} from 'lucide-react';
import { api, apiBase, apiDocsUrl } from '../../lib/api';
import { useAuth } from '../../app/auth';
import { useTheme } from '../../app/theme';
import { FlowDiagram } from '../../components/marketing/FlowDiagram';
import { ConnectorMark, Logo } from '../../components/ui/Brand';
import { buttonClass } from '../../components/ui/Button';
import { CodeBlock } from '../../components/ui/Data';

const GATEWAYS = [
  { code: 'stripe', name: 'Stripe' },
  { code: 'razorpay', name: 'Razorpay' },
  { code: 'cashfree', name: 'Cashfree' },
  { code: 'payu', name: 'PayU' },
  { code: 'adyen', name: 'Adyen' },
];

const FEATURES: { icon: LucideIcon; title: string; body: string }[] = [
  { icon: GitBranch, title: 'Rules-based routing', body: 'Route by currency, method, amount or metadata. Pick priority order, weighted splits, or the gateway with the best recent success rate.' },
  { icon: RefreshCcwDot, title: 'Automatic failover', body: 'Circuit breakers take a failing gateway out of rotation and the next one on the route takes over, without a code change on your side.' },
  { icon: LayoutTemplate, title: 'Hosted checkout', body: 'A fast, branded payment page that hands off to each gateway’s own flow, including Razorpay’s and Cashfree’s checkout SDKs, then brings customers back.' },
  { icon: Webhook, title: 'Signed webhooks', body: 'HMAC-signed events for every payment, refund and case, retried with backoff and inspectable delivery by delivery.' },
  { icon: Scale, title: 'Reconciliation', body: 'Open payments are polled against the gateways, and anything that doesn’t add up becomes a case your team can resolve with a note.' },
  { icon: ShieldCheck, title: 'Built for production', body: 'Encrypted gateway credentials, scoped API keys, idempotent writes, role-based access and a full audit log.' },
];

const sample = (host: string) => `curl ${host}/api/v1/payments \\
  -H "Authorization: Bearer $FLUXPAY_SECRET_KEY" \\
  -H "Idempotency-Key: order_1042" \\
  -H "Content-Type: application/json" \\
  -d '{ "amount": 49900, "currency": "INR", "orderId": "order_1042" }'

{
  "data": {
    "id": "6f1c…",
    "status": "REQUIRES_ACTION",
    "connector": "razorpay",
    "checkoutUrl": "${host}/pay/6f1c…",
    "routing": { "strategy": "PRIORITY", "summary": "Matched rule 'UPI in India'…" }
  }
}`;

function Reveal({ children, delay = 0, className }: { children: ReactNode; delay?: number; className?: string }) {
  const reduce = useReducedMotion();
  return (
    <motion.div
      className={className}
      initial={reduce ? false : { opacity: 0, y: 18 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, margin: '-60px' }}
      transition={{ duration: 0.6, delay, ease: [0.16, 1, 0.3, 1] }}
    >
      {children}
    </motion.div>
  );
}

export default function LandingPage() {
  const { status } = useAuth();
  const { resolved, setPreference } = useTheme();
  const config = useQuery({ queryKey: ['public-config'], queryFn: api.auth.config, staleTime: 5 * 60_000, retry: false });
  const signedIn = status === 'authenticated';
  const signupEnabled = config.data?.signupEnabled ?? false;
  const primary = signedIn ? { to: '/dashboard', label: 'Open dashboard' } : signupEnabled ? { to: '/register', label: 'Create an account' } : { to: '/login', label: 'Sign in' };

  return (
    <div className="min-h-screen bg-bg text-ink">
      <header className="sticky top-0 z-40 border-b border-line/70 bg-bg/75 backdrop-blur-xl">
        <nav className="mx-auto flex h-16 max-w-6xl items-center gap-6 px-5 sm:px-8">
          <Link to="/" aria-label="FluxPay home" className="rounded-lg">
            <Logo />
          </Link>
          <div className="hidden items-center gap-5 text-[13.5px] text-ink-2 md:flex">
            <a href="#features" className="hover:text-ink">
              Features
            </a>
            <a href="#how" className="hover:text-ink">
              How it works
            </a>
            <a href="#developers" className="hover:text-ink">
              Developers
            </a>
          </div>
          <div className="ml-auto flex items-center gap-2">
            <button
              type="button"
              onClick={(e) => setPreference(resolved === 'dark' ? 'light' : 'dark', { x: e.clientX, y: e.clientY })}
              className="inline-flex h-9 w-9 items-center justify-center rounded-lg text-ink-2 hover:bg-surface-3 hover:text-ink"
              aria-label={resolved === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
            >
              {resolved === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
            </button>
            {!signedIn && primary.to !== '/login' && (
              <Link to="/login" className={buttonClass('ghost', 'md', 'hidden sm:inline-flex')}>
                Sign in
              </Link>
            )}
            <Link to={primary.to} className={buttonClass('primary', 'md')}>
              {primary.label}
            </Link>
          </div>
        </nav>
      </header>

      <main>
        <section className="relative overflow-hidden">
          <div aria-hidden="true" className="bg-grid mask-radial pointer-events-none absolute inset-0 opacity-60" />
          <div aria-hidden="true" className="pointer-events-none absolute -top-40 left-1/2 h-[520px] w-[900px] -translate-x-1/2 rounded-full bg-accent/20 blur-[120px]" />
          <div className="relative mx-auto grid max-w-6xl items-center gap-12 px-5 pb-20 pt-16 sm:px-8 lg:grid-cols-[1.05fr_1fr] lg:pb-28 lg:pt-24">
            <div>
              <Reveal>
                <span className="inline-flex items-center gap-2 rounded-full bg-surface px-3 py-1 text-[12.5px] font-medium text-ink-2 shadow-card">
                  <Zap className="h-3.5 w-3.5 text-accent-text" /> Payment orchestration for growing businesses
                </span>
              </Reveal>
              <Reveal delay={0.05}>
                <h1 className="mt-6 text-balance text-[42px] font-semibold leading-[1.05] tracking-[-0.035em] sm:text-[56px]">
                  One integration.{' '}
                  <span className="animate-gradient-pan bg-[linear-gradient(90deg,rgb(var(--accent)),#c026d3,#0ea5e9,rgb(var(--accent)))] bg-[length:300%_100%] bg-clip-text text-transparent">
                    Every gateway.
                  </span>
                </h1>
              </Reveal>
              <Reveal delay={0.1}>
                <p className="mt-5 max-w-xl text-[16.5px] leading-relaxed text-ink-2">
                  FluxPay sends each payment to the right gateway, fails over when one goes down, and keeps every payment, refund and webhook reconciled in one dashboard.
                </p>
              </Reveal>
              <Reveal delay={0.15} className="mt-8 flex flex-wrap items-center gap-3">
                <Link to={primary.to} className={buttonClass('primary', 'lg')}>
                  {primary.label} <ArrowRight className="h-4 w-4" />
                </Link>
                <a href={apiDocsUrl} target="_blank" rel="noopener noreferrer" className={buttonClass('secondary', 'lg')}>
                  <BookOpen className="h-4 w-4" /> API reference
                </a>
              </Reveal>
              <Reveal delay={0.2} className="mt-10">
                <div className="text-[12px] font-medium uppercase tracking-[0.08em] text-ink-3">Connects to</div>
                <div className="mt-3 flex flex-wrap gap-x-5 gap-y-3">
                  {GATEWAYS.map((g, i) => (
                    <motion.span
                      key={g.code}
                      initial={{ opacity: 0, y: 6 }}
                      animate={{ opacity: 1, y: 0 }}
                      transition={{ delay: 0.35 + i * 0.06 }}
                      className="inline-flex items-center gap-2 text-[13.5px] font-medium text-ink-2"
                    >
                      <ConnectorMark code={g.code} size="sm" /> {g.name}
                    </motion.span>
                  ))}
                </div>
              </Reveal>
            </div>
            <Reveal delay={0.1}>
              <div className="relative">
                <div aria-hidden="true" className="absolute -inset-6 rounded-[32px] bg-gradient-to-br from-accent/15 via-transparent to-sky-500/10 blur-2xl" />
                <div className="relative overflow-hidden rounded-3xl bg-surface/80 p-4 shadow-pop ring-1 ring-line backdrop-blur">
                  <FlowDiagram />
                </div>
              </div>
            </Reveal>
          </div>
        </section>

        <section id="features" className="scroll-mt-20 border-t border-line bg-surface/50">
          <div className="mx-auto max-w-6xl px-5 py-20 sm:px-8 lg:py-24">
            <Reveal className="max-w-2xl">
              <h2 className="text-[30px] font-semibold tracking-[-0.025em] sm:text-[36px]">Everything between your checkout and the banks</h2>
              <p className="mt-3 text-[15.5px] leading-relaxed text-ink-2">Keep your gateway contracts. FluxPay sits in front of them and does the routing, retries, bookkeeping and notifications.</p>
            </Reveal>
            <div className="mt-12 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {FEATURES.map((f, i) => (
                <Reveal key={f.title} delay={i * 0.05}>
                  <motion.div whileHover={{ y: -3 }} transition={{ type: 'spring', stiffness: 400, damping: 28 }} className="card h-full p-6 transition-shadow hover:shadow-pop">
                    <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-accent/10 text-accent-text">
                      <f.icon className="h-5 w-5" />
                    </div>
                    <h3 className="mt-5 text-[16px] font-semibold">{f.title}</h3>
                    <p className="mt-2 text-[14px] leading-relaxed text-ink-3">{f.body}</p>
                  </motion.div>
                </Reveal>
              ))}
            </div>
          </div>
        </section>

        <section id="how" className="scroll-mt-20 border-t border-line">
          <div className="mx-auto max-w-6xl px-5 py-20 sm:px-8 lg:py-24">
            <Reveal className="max-w-2xl">
              <h2 className="text-[30px] font-semibold tracking-[-0.025em] sm:text-[36px]">Live in an afternoon</h2>
            </Reveal>
            <ol className="relative mt-12 grid gap-8 md:grid-cols-3">
              <motion.span
                aria-hidden="true"
                className="absolute left-0 right-0 top-5 hidden h-px origin-left bg-gradient-to-r from-accent/60 via-line-strong to-transparent md:block"
                initial={{ scaleX: 0 }}
                whileInView={{ scaleX: 1 }}
                viewport={{ once: true }}
                transition={{ duration: 1.1, ease: [0.16, 1, 0.3, 1] }}
              />
              {[
                { icon: KeyRound, title: 'Connect your gateways', body: 'Paste each gateway’s API keys under Connectors. FluxPay verifies them, encrypts them and shows the webhook URL to register.' },
                { icon: GitBranch, title: 'Set your routing', body: 'Start with connector priority, then add rules for currencies, methods or amounts. Test any payment in the routing simulator.' },
                { icon: Zap, title: 'Create payments', body: 'Call one API from your server, redirect customers to the hosted checkout, and fulfil orders from signed webhooks.' },
              ].map((step, i) => (
                <Reveal key={step.title} delay={0.1 + i * 0.12}>
                  <li className="relative">
                    <div className="relative z-10 flex h-10 w-10 items-center justify-center rounded-full bg-surface text-accent-text shadow-card ring-1 ring-line">
                      <step.icon className="h-[18px] w-[18px]" />
                    </div>
                    <div className="mt-5 text-[12.5px] font-medium text-ink-3">Step {i + 1}</div>
                    <h3 className="mt-1 text-[17px] font-semibold">{step.title}</h3>
                    <p className="mt-2 text-[14px] leading-relaxed text-ink-3">{step.body}</p>
                  </li>
                </Reveal>
              ))}
            </ol>
          </div>
        </section>

        <section id="developers" className="scroll-mt-20 border-t border-line bg-surface/50">
          <div className="mx-auto grid max-w-6xl items-center gap-12 px-5 py-20 sm:px-8 lg:grid-cols-[0.9fr_1.1fr] lg:py-24">
            <Reveal>
              <h2 className="text-[30px] font-semibold tracking-[-0.025em] sm:text-[36px]">An API that explains itself</h2>
              <p className="mt-3 text-[15.5px] leading-relaxed text-ink-2">
                Every payment records which rule matched, which gateways were skipped and why, and every attempt along the way. Idempotency keys make retries safe, and the full OpenAPI reference ships with the server.
              </p>
              <ul className="mt-6 space-y-2.5 text-[14px] text-ink-2">
                {['REST + JSON with predictable errors and request IDs', 'Idempotency-Key on every money-moving call', 'Webhooks signed with HMAC-SHA256 and timestamped', 'Test and live gateway keys side by side'].map((item) => (
                  <li key={item} className="flex items-start gap-2.5">
                    <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-good-text" />
                    {item}
                  </li>
                ))}
              </ul>
            </Reveal>
            <Reveal delay={0.1}>
              <CodeBlock code={sample(apiBase)} title="Create a payment" />
            </Reveal>
          </div>
        </section>

        <section className="border-t border-line">
          <div className="mx-auto max-w-6xl px-5 py-20 sm:px-8">
            <Reveal>
              <div className="relative overflow-hidden rounded-3xl bg-ink px-8 py-14 text-center text-bg sm:px-14">
                <div aria-hidden="true" className="bg-dots pointer-events-none absolute inset-0 opacity-20" />
                <div aria-hidden="true" className="pointer-events-none absolute -bottom-24 left-1/2 h-64 w-[640px] -translate-x-1/2 rounded-full bg-accent/50 blur-[100px]" />
                <h2 className="relative text-balance text-[28px] font-semibold tracking-[-0.025em] sm:text-[36px]">Stop betting your revenue on one gateway</h2>
                <p className="relative mx-auto mt-3 max-w-xl text-[15.5px] leading-relaxed opacity-75">Connect a second gateway, add a rule, and FluxPay keeps payments flowing when the first one stumbles.</p>
                <div className="relative mt-8 flex flex-wrap justify-center gap-3">
                  <Link to={primary.to} className={buttonClass('primary', 'lg')}>
                    {primary.label} <ArrowRight className="h-4 w-4" />
                  </Link>
                </div>
              </div>
            </Reveal>
          </div>
        </section>
      </main>

      <footer className="border-t border-line">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-5 py-8 text-[13px] text-ink-3 sm:px-8">
          <Logo />
          <div className="flex items-center gap-5">
            <a href={apiDocsUrl} target="_blank" rel="noopener noreferrer" className="hover:text-ink">
              API reference
            </a>
            <Link to="/login" className="hover:text-ink">
              Sign in
            </Link>
            <span>© {new Date().getFullYear()} FluxPay</span>
          </div>
        </div>
      </footer>
    </div>
  );
}
