import { useEffect, useMemo, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import { useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import {
  ArrowRight,
  Ban,
  CalendarClock,
  Clock,
  CreditCard,
  FlaskConical,
  Hourglass,
  Landmark,
  Lock,
  Mail,
  RotateCw,
  ShieldCheck,
  Smartphone,
  TriangleAlert,
  Wallet,
  type LucideIcon,
} from 'lucide-react';
import { api, isApiError, type CheckoutCredentials } from '../../lib/api';
import type { CheckoutSession } from '../../lib/types';
import { formatDateTime, formatMoney, initials, methodLabel, shortId } from '../../lib/format';
import { isHexColor, readableTextOn, withAlpha } from '../../lib/color';
import { useNow } from '../../lib/hooks';
import { Spinner } from '../../components/ui/Feedback';
import { LogoMark } from '../../components/ui/Brand';
import { performNextAction } from './nextAction';

const METHOD_ICONS: Record<string, LucideIcon> = { CARD: CreditCard, UPI: Smartphone, NETBANKING: Landmark, WALLET: Wallet, EMI: CalendarClock, PAYLATER: Clock };
const DEFAULT_BRAND = '#5b4cf0';
const POLL_FAST_MS = 3000;
const POLL_SLOW_MS = 6000;
const POLL_FAST_FOR_MS = 30_000;
const POLL_GIVE_UP_MS = 180_000;
const RETURN_DELAY_S = 6;

type View = 'pay' | 'choose' | 'processing' | 'succeeded' | 'failed' | 'cancelled' | 'expired';

function viewOf(s: CheckoutSession, now: number): View {
  if (s.status === 'SUCCEEDED') return 'succeeded';
  if (s.status === 'CANCELLED') return 'cancelled';
  if (s.status === 'EXPIRED') return 'expired';
  if (s.status === 'FAILED') return 'failed';
  if (s.status === 'PROCESSING' || s.attemptStatus === 'PROCESSING' || s.attemptStatus === 'INITIATING') return 'processing';
  if (s.expiresAt && Date.parse(s.expiresAt) <= now) return 'expired';
  if (s.nextAction && s.attemptStatus === 'REQUIRES_ACTION') return 'pay';
  if (s.canRetry) return 'choose';
  return 'failed';
}

interface Credentials {
  credentials: CheckoutCredentials;
  returnedFromGateway: boolean;
  invalidReturn: boolean;
  present: boolean;
}

const credentialCache = new Map<string, Credentials>();

/**
 * Reads the checkout credentials once per page load: the client secret from the URL fragment and the return
 * token from ?rt=. Both move to sessionStorage (so a reload keeps working) and are removed from the address bar.
 */
function readCredentials(paymentId: string): Credentials {
  const cached = credentialCache.get(paymentId);
  if (cached) return cached;
  const secretKey = `fluxpay.checkout.${paymentId}.secret`;
  const tokenKey = `fluxpay.checkout.${paymentId}.rt`;
  const read = (key: string) => {
    try {
      return sessionStorage.getItem(key);
    } catch {
      return null;
    }
  };
  const write = (key: string, value: string) => {
    try {
      sessionStorage.setItem(key, value);
    } catch {
      /* private mode: the in-memory cache keeps it for this page view */
    }
  };
  const url = new URL(window.location.href);
  let fragment = '';
  try {
    fragment = decodeURIComponent(url.hash.replace(/^#/, '')).replace(/^secret=/, '').trim();
  } catch {
    fragment = '';
  }
  const returnToken = url.searchParams.get('rt');
  const invalidReturn = url.searchParams.get('error') === 'invalid_return';
  const clientSecret = fragment || read(secretKey);
  const token = returnToken || read(tokenKey);
  if (fragment) write(secretKey, fragment);
  if (returnToken) write(tokenKey, returnToken);
  if (fragment || returnToken || invalidReturn) {
    url.hash = '';
    url.searchParams.delete('rt');
    url.searchParams.delete('error');
    window.history.replaceState(window.history.state, '', url.pathname + url.search);
  }
  const result: Credentials = {
    credentials: { clientSecret, returnToken: token },
    returnedFromGateway: Boolean(returnToken),
    invalidReturn,
    present: Boolean(clientSecret || token),
  };
  credentialCache.set(paymentId, result);
  return result;
}

/** Only ever send customers back to web pages. */
function safeReturnUrl(url: string | null): string | null {
  return url && /^https?:\/\//i.test(url) ? url : null;
}

export default function CheckoutPage() {
  const { paymentId = '' } = useParams();
  const queryClient = useQueryClient();
  const reduceMotion = useReducedMotion();
  const { credentials, returnedFromGateway, invalidReturn, present } = useMemo(() => readCredentials(paymentId), [paymentId]);
  const firstLoad = useRef(true);
  const processingSince = useRef<number | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [launching, setLaunching] = useState(false);
  const [method, setMethod] = useState<string | null>(null);
  const now = useNow(1000);

  const session = useQuery({
    queryKey: ['checkout', paymentId],
    queryFn: () => {
      // Sync with the gateway on return and while confirming; a plain read otherwise.
      const sync = (firstLoad.current && returnedFromGateway) || processingSince.current !== null;
      firstLoad.current = false;
      return sync ? api.checkout.refresh(paymentId, credentials) : api.checkout.session(paymentId, credentials);
    },
    enabled: present && paymentId !== '',
    retry: (count, error) => !(isApiError(error) && error.status > 0 && error.status < 500) && count < 2,
    refetchOnWindowFocus: true,
    refetchInterval: (query) => {
      const data = query.state.data;
      if (!data || viewOf(data, Date.now()) !== 'processing') {
        processingSince.current = null;
        return false;
      }
      processingSince.current ??= Date.now();
      const waited = Date.now() - processingSince.current;
      if (waited > POLL_GIVE_UP_MS) return false;
      return waited < POLL_FAST_FOR_MS ? POLL_FAST_MS : POLL_SLOW_MS;
    },
  });

  const s = session.data;
  const view = s ? viewOf(s, now) : null;
  const brand = isHexColor(s?.merchant.brandColor) ? s!.merchant.brandColor! : DEFAULT_BRAND;
  const style = { '--brand': brand, '--brand-ink': readableTextOn(brand), '--brand-soft': withAlpha(brand, 0.08) } as CSSProperties;

  useEffect(() => {
    document.title = s ? `Pay ${s.merchant.name} · ${formatMoney(s.amount, s.currency)}` : 'Secure checkout';
  }, [s]);

  // When the countdown reaches zero, ask the server, which closes the payment.
  const expiresIn = s?.expiresAt ? Date.parse(s.expiresAt) - now : null;
  useEffect(() => {
    if (s && expiresIn !== null && expiresIn <= 0 && (view === 'pay' || view === 'choose')) void session.refetch();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [expiresIn !== null && expiresIn <= 0]);

  const launch = async (target: CheckoutSession) => {
    if (!target.nextAction) return;
    setActionError(null);
    setLaunching(true);
    try {
      await performNextAction(target.nextAction, {
        onDismiss: () => {
          setLaunching(false);
          void session.refetch();
        },
      });
      // Redirects leave the page; the modal SDK keeps us here until it is dismissed or redirects.
      if (target.nextAction.type === 'SDK' && target.nextAction.sdk !== 'razorpay') setLaunching(false);
    } catch (e) {
      setLaunching(false);
      setActionError(e instanceof Error ? e.message : 'The payment could not be started.');
    }
  };

  const retry = useMutation({
    mutationFn: () => api.checkout.retry(paymentId, credentials, method ?? undefined),
    onSuccess: (next) => {
      queryClient.setQueryData(['checkout', paymentId], next);
      if (next.nextAction && next.attemptStatus === 'REQUIRES_ACTION') void launch(next);
    },
    onError: (e) => {
      setActionError(e instanceof Error ? e.message : 'The payment could not be started.');
      void session.refetch();
    },
  });

  // After a gateway- or bank-side decline, move the customer to the next gateway without making them look for
  // "Try again". Once per declined attempt (remembered across reloads), and never while a result is pending:
  // the server only sets autoSwitchTo for a definite decline with retries left.
  const [autoSwitch, setAutoSwitch] = useState<{ from: string | null; to: string } | null>(null);
  useEffect(() => {
    if (!s?.autoSwitchTo || (view !== 'pay' && view !== 'choose') || retry.isPending || launching || autoSwitch) return;
    const key = `fluxpay.checkout.${paymentId}.auto.${s.attemptsUsed}`;
    try {
      if (sessionStorage.getItem(key)) return;
      sessionStorage.setItem(key, '1');
    } catch {
      /* private mode: switch anyway, once for this page view */
    }
    setAutoSwitch({ from: s.connectorName, to: s.autoSwitchTo });
    // Not cleared on re-render: once announced, the switch goes ahead (a page refresh in between is harmless).
    window.setTimeout(() => retry.mutate(), 1800);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [s?.autoSwitchTo, s?.attemptsUsed, view]);
  useEffect(() => {
    if (retry.isError || retry.isSuccess) setAutoSwitch(null);
  }, [retry.isError, retry.isSuccess]);

  const cancel = useMutation({
    mutationFn: () => api.checkout.cancel(paymentId, credentials),
    onSuccess: (next) => queryClient.setQueryData(['checkout', paymentId], next),
    onError: (e) => setActionError(e instanceof Error ? e.message : 'The payment could not be cancelled.'),
  });

  // ---- Unusable links ----------------------------------------------------------------------------------------

  if (!present || (session.isError && !s)) {
    const invalid = !present || (isApiError(session.error) && session.error.status >= 400 && session.error.status < 500);
    return (
      <Shell style={style}>
        <StateCard
          icon={invalid ? <Ban /> : <TriangleAlert />}
          tone="bad"
          title={invalid ? 'This payment link isn’t valid' : 'We couldn’t load this payment'}
          body={
            invalid
              ? 'It may have been copied incompletely, or it has already been used on another device. Go back to the store and start the payment again.'
              : session.error instanceof Error
                ? session.error.message
                : 'Check your connection and try again.'
          }
          action={
            !invalid && (
              <BrandButton onClick={() => void session.refetch()} loading={session.isFetching}>
                <RotateCw className="h-4 w-4" /> Try again
              </BrandButton>
            )
          }
        />
      </Shell>
    );
  }

  if (!s || !view) {
    return (
      <Shell style={style}>
        <div className="card flex h-[420px] items-center justify-center rounded-2xl">
          <Spinner className="h-6 w-6 text-ink-3" />
        </div>
      </Shell>
    );
  }

  const amount = formatMoney(s.amount, s.currency);
  const waitedTooLong = view === 'processing' && processingSince.current !== null && now - processingSince.current > POLL_GIVE_UP_MS;
  const methods = s.paymentMethod ? [] : s.availableMethods;

  return (
    <Shell style={style} testMode={s.mode?.toUpperCase() === 'TEST'}>
      <motion.div
        initial={reduceMotion ? false : { opacity: 0, y: 14, scale: 0.985 }}
        animate={{ opacity: 1, y: 0, scale: 1 }}
        transition={{ duration: 0.5, ease: [0.16, 1, 0.3, 1] }}
        className="overflow-hidden rounded-2xl bg-surface shadow-pop ring-1 ring-line"
      >
        <div className="h-1.5 bg-[color:var(--brand)]" />
        <div className="p-6 sm:p-7">
          <header className="flex items-center gap-3">
            <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-[color:var(--brand)] text-[15px] font-semibold text-[color:var(--brand-ink)]">{initials(s.merchant.name)}</div>
            <div className="min-w-0">
              <div className="truncate text-[15px] font-semibold">{s.merchant.name}</div>
              <div className="truncate text-[12.5px] text-ink-3">
                {s.merchant.websiteUrl ? (
                  <a href={s.merchant.websiteUrl} rel="noopener noreferrer" className="hover:underline">
                    {s.merchant.websiteUrl.replace(/^https?:\/\//, '').replace(/\/$/, '')}
                  </a>
                ) : (
                  'Secure checkout'
                )}
              </div>
            </div>
          </header>

          <div className="mt-7">
            <div className="text-[12.5px] text-ink-3">{view === 'succeeded' ? 'Amount paid' : 'Amount due'}</div>
            <div className="mt-1 text-[38px] font-semibold leading-none tracking-tight tabular">{amount}</div>
            {(s.description || s.orderId) && (
              <div className="mt-3 space-y-0.5 text-[13px] text-ink-2">
                {s.description && <div>{s.description}</div>}
                {s.orderId && <div className="font-mono text-[12px] text-ink-3">Order {s.orderId}</div>}
              </div>
            )}
            {s.customer && (s.customer.email || s.customer.phone) && view !== 'succeeded' && (
              <div className="mt-3 text-[12.5px] text-ink-3">Paying as {[s.customer.name, s.customer.email ?? s.customer.phone].filter(Boolean).join(' · ')}</div>
            )}
          </div>

          <div className="mt-7">
            {invalidReturn && view !== 'succeeded' && (
              <Notice tone="warn">We couldn’t confirm your return from the payment page. Your payment status is shown below.</Notice>
            )}
            {autoSwitch && !actionError && (
              <Notice tone="warn" title={`${autoSwitch.from ?? 'The payment provider'} couldn’t complete this payment`}>
                <span className="inline-flex items-center gap-2">
                  <Spinner className="h-3.5 w-3.5" /> Continuing with {autoSwitch.to}… You haven’t been charged for the last try.
                </span>
              </Notice>
            )}
            {actionError && <Notice tone="bad">{actionError}</Notice>}
            <AnimatePresence mode="wait" initial={false}>
              <motion.div
                key={view}
                initial={reduceMotion ? false : { opacity: 0, y: 10 }}
                animate={{ opacity: 1, y: 0 }}
                exit={reduceMotion ? undefined : { opacity: 0, y: -8, transition: { duration: 0.15 } }}
                transition={{ duration: 0.32, ease: [0.16, 1, 0.3, 1] }}
              >
                {view === 'pay' && (
                  <div className="space-y-4">
                    {s.paymentMethod && <MethodPill method={s.paymentMethod} />}
                    <BrandButton onClick={() => void launch(s)} loading={launching} size="lg">
                      <Lock className="h-4 w-4" /> Pay {amount}
                    </BrandButton>
                    {s.connectorName && <p className="text-center text-[12.5px] text-ink-3">You’ll finish on {s.connectorName}’s secure payment page.</p>}
                    {s.canRetry && s.attemptsUsed > 0 && (
                      <p className="text-center text-[12.5px] text-ink-3">
                        {s.connectorName ? `Having trouble on ${s.connectorName}’s page?` : 'Having trouble?'}{' '}
                        <button
                          type="button"
                          onClick={() => {
                            if (window.confirm('Start a new attempt? We’ll stop this one and use another payment provider if one is available. You won’t be charged twice.')) retry.mutate();
                          }}
                          disabled={retry.isPending || launching}
                          className="font-medium text-ink-2 underline-offset-2 hover:text-ink hover:underline disabled:opacity-50"
                        >
                          {retry.isPending ? 'Switching…' : 'Pay another way'}
                        </button>
                      </p>
                    )}
                  </div>
                )}

                {view === 'choose' && (
                  <div className="space-y-4">
                    {s.failureMessage && s.attemptsUsed > 0 && (
                      <Notice tone="bad" title="Your last attempt didn’t go through">
                        {s.failureMessage} You haven’t been charged for it.
                      </Notice>
                    )}
                    {methods.length > 1 && (
                      <div role="radiogroup" aria-label="Payment method" className="grid grid-cols-2 gap-2">
                        {methods.map((m) => {
                          const Icon = METHOD_ICONS[m] ?? CreditCard;
                          const active = method === m;
                          return (
                            <button
                              key={m}
                              type="button"
                              role="radio"
                              aria-checked={active}
                              onClick={() => setMethod(active ? null : m)}
                              className={clsx(
                                'relative flex h-12 items-center gap-2.5 rounded-xl px-3.5 text-left text-[13.5px] ring-1 ring-inset transition-colors',
                                active ? 'bg-[color:var(--brand-soft)] font-medium ring-transparent' : 'ring-line hover:ring-line-strong',
                              )}
                            >
                              {active && (
                                <motion.span
                                  layoutId="method-ring"
                                  className="absolute inset-0 rounded-xl"
                                  style={{ boxShadow: 'inset 0 0 0 1.5px var(--brand)' }}
                                  transition={{ type: 'spring', stiffness: 500, damping: 38 }}
                                />
                              )}
                              <Icon className="h-4 w-4 text-ink-3" />
                              {methodLabel(m)}
                            </button>
                          );
                        })}
                      </div>
                    )}
                    {s.paymentMethod && <MethodPill method={s.paymentMethod} />}
                    <BrandButton onClick={() => retry.mutate()} loading={retry.isPending || launching} size="lg">
                      <Lock className="h-4 w-4" /> {s.attemptsUsed > 0 ? 'Try again' : 'Pay'} {amount}
                    </BrandButton>
                    {s.attemptsUsed > 0 && (
                      <p className="text-center text-[12px] text-ink-3">
                        Attempt {Math.min(s.attemptsUsed + 1, s.maxAttempts)} of {s.maxAttempts}
                        {methods.length > 1 && !method ? ' · choose a method, or pick on the next page' : ''}
                      </p>
                    )}
                  </div>
                )}

                {view === 'processing' && (
                  <div className="flex flex-col items-center py-4 text-center">
                    <div className="relative h-16 w-16">
                      <motion.span
                        className="absolute inset-0 rounded-full border-[3px] border-[color:var(--brand-soft)] border-t-[color:var(--brand)]"
                        animate={reduceMotion ? undefined : { rotate: 360 }}
                        transition={{ repeat: Infinity, duration: 0.9, ease: 'linear' }}
                      />
                      <ShieldCheck className="absolute inset-0 m-auto h-6 w-6 text-[color:var(--brand)]" />
                    </div>
                    <div className="mt-5 text-[16px] font-semibold">{waitedTooLong ? 'Still confirming with your bank' : 'Confirming your payment'}</div>
                    <p className="mt-1.5 max-w-[320px] text-[13px] leading-relaxed text-ink-3">
                      {waitedTooLong
                        ? `This is taking longer than usual. You can close this page: ${s.merchant.name} will be told as soon as it completes.`
                        : `${s.connectorName ? `${s.connectorName} is` : 'The gateway is'} confirming it with your bank. This usually takes a few seconds; please keep this page open.`}
                    </p>
                    {waitedTooLong && (
                      <button onClick={() => void session.refetch()} className="mt-4 inline-flex items-center gap-1.5 text-[13px] font-medium text-[color:var(--brand)] hover:underline">
                        <RotateCw className={clsx('h-3.5 w-3.5', session.isFetching && 'animate-spin')} /> Check again
                      </button>
                    )}
                  </div>
                )}

                {view === 'succeeded' && <Succeeded session={s} amount={amount} />}

                {view === 'failed' && (
                  <Outcome
                    icon={<FailedMark />}
                    title="Payment failed"
                    body={`${s.failureMessage ? `${s.failureMessage} ` : ''}No money was taken. You can go back to ${s.merchant.name} and try again.`}
                    session={s}
                  />
                )}
                {view === 'cancelled' && <Outcome icon={<IconCircle icon={Ban} />} title="Payment cancelled" body="This payment was cancelled and nothing was charged." session={s} />}
                {view === 'expired' && <Outcome icon={<IconCircle icon={Hourglass} />} title="This payment link has expired" body={`Nothing was charged. Go back to ${s.merchant.name} to start a new payment.`} session={s} />}
              </motion.div>
            </AnimatePresence>
          </div>

          {(view === 'pay' || view === 'choose') && (
            <div className="mt-5 flex items-center justify-between text-[12.5px] text-ink-3">
              {expiresIn !== null && expiresIn > 0 ? <Countdown ms={expiresIn} /> : <span />}
              {s.canCancel && (
                <button
                  onClick={() => {
                    if (window.confirm('Cancel this payment? You won’t be charged.')) cancel.mutate();
                  }}
                  disabled={cancel.isPending}
                  className="font-medium hover:text-ink hover:underline"
                >
                  Cancel payment
                </button>
              )}
            </div>
          )}
        </div>
      </motion.div>

      <footer className="mt-5 flex flex-wrap items-center justify-center gap-x-4 gap-y-2 text-[12px] text-ink-3">
        <span className="inline-flex items-center gap-1.5">
          <Lock className="h-3 w-3" /> Secured by <LogoMark className="h-3.5 w-3.5" /> <span className="font-medium text-ink-2">FluxPay</span>
        </span>
        {s.merchant.supportEmail && (
          <a href={`mailto:${s.merchant.supportEmail}`} className="inline-flex items-center gap-1.5 hover:text-ink">
            <Mail className="h-3 w-3" /> {s.merchant.supportEmail}
          </a>
        )}
        <span className="font-mono">Ref {shortId(s.id)}</span>
      </footer>
    </Shell>
  );
}

// ---- Pieces ---------------------------------------------------------------------------------------------------

function Shell({ children, style, testMode = false }: { children: ReactNode; style: CSSProperties; testMode?: boolean }) {
  return (
    <div className="relative min-h-dvh overflow-hidden bg-bg" style={style}>
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-x-0 top-0 h-[420px] opacity-90"
        style={{ background: 'radial-gradient(60% 100% at 50% 0%, var(--brand-soft), transparent 70%)' }}
      />
      {testMode && (
        <div className="relative z-10 flex items-center justify-center gap-2 bg-warn/[0.16] px-4 py-2 text-[12.5px] font-medium text-warn-text">
          <FlaskConical className="h-3.5 w-3.5" /> Test mode · no real money moves
        </div>
      )}
      <main className="relative mx-auto w-full max-w-[460px] px-4 pb-12 pt-10 sm:pt-16">{children}</main>
    </div>
  );
}

function BrandButton({ children, onClick, loading = false, size = 'md' }: { children: ReactNode; onClick: () => void; loading?: boolean; size?: 'md' | 'lg' }) {
  return (
    <motion.button
      type="button"
      onClick={onClick}
      disabled={loading}
      whileTap={{ scale: 0.985 }}
      className={clsx(
        'relative flex w-full items-center justify-center gap-2 overflow-hidden rounded-xl bg-[color:var(--brand)] font-semibold text-[color:var(--brand-ink)] shadow-[0_1px_2px_rgb(0_0_0/0.12),inset_0_1px_0_rgb(255_255_255/0.18)] transition-[filter] hover:brightness-110 disabled:cursor-wait disabled:opacity-80',
        size === 'lg' ? 'h-12 text-[15px]' : 'h-10 text-[14px]',
      )}
    >
      {loading ? <Spinner className="h-4 w-4" /> : children}
    </motion.button>
  );
}

function MethodPill({ method }: { method: string }) {
  const Icon = METHOD_ICONS[method] ?? CreditCard;
  return (
    <div className="flex items-center gap-2 rounded-xl bg-surface-2 px-3.5 py-3 text-[13.5px] ring-1 ring-inset ring-line">
      <Icon className="h-4 w-4 text-ink-3" /> Pay with <span className="font-medium">{methodLabel(method)}</span>
    </div>
  );
}

function Notice({ tone, title, children }: { tone: 'warn' | 'bad'; title?: string; children: ReactNode }) {
  return (
    <motion.div
      initial={{ opacity: 0, height: 0 }}
      animate={{ opacity: 1, height: 'auto' }}
      className={clsx('mb-4 overflow-hidden rounded-xl px-3.5 py-3 text-[13px] leading-relaxed ring-1 ring-inset', tone === 'bad' ? 'bg-bad/[0.07] text-bad-text ring-bad/20' : 'bg-warn/[0.10] text-warn-text ring-warn/25')}
      role={tone === 'bad' ? 'alert' : 'status'}
    >
      {title && <div className="font-semibold">{title}</div>}
      <div className={title ? 'mt-0.5 opacity-90' : undefined}>{children}</div>
    </motion.div>
  );
}

function Countdown({ ms }: { ms: number }) {
  const total = Math.max(0, Math.floor(ms / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const sec = total % 60;
  const urgent = total < 120;
  const text = h > 0 ? `${h}h ${m}m` : `${m}:${String(sec).padStart(2, '0')}`;
  return (
    <span className={clsx('inline-flex items-center gap-1.5 tabular', urgent && 'font-medium text-warn-text')}>
      <Clock className="h-3.5 w-3.5" /> Expires in {text}
    </span>
  );
}

function IconCircle({ icon: Icon }: { icon: LucideIcon }) {
  return (
    <motion.div initial={{ scale: 0.6, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} transition={{ type: 'spring', stiffness: 380, damping: 22 }} className="flex h-16 w-16 items-center justify-center rounded-full bg-surface-3 text-ink-2">
      <Icon className="h-7 w-7" />
    </motion.div>
  );
}

function FailedMark() {
  return (
    <motion.div initial={{ scale: 0.6, opacity: 0 }} animate={{ scale: 1, opacity: 1, x: [0, -6, 6, -4, 4, 0] }} transition={{ duration: 0.5 }} className="flex h-16 w-16 items-center justify-center rounded-full bg-bad/10 text-bad">
      <svg viewBox="0 0 24 24" className="h-7 w-7" fill="none" stroke="currentColor" strokeWidth={2.5} strokeLinecap="round">
        <motion.path d="M7 7l10 10" initial={{ pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ delay: 0.15, duration: 0.25 }} />
        <motion.path d="M17 7L7 17" initial={{ pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ delay: 0.3, duration: 0.25 }} />
      </svg>
    </motion.div>
  );
}

function ReturnLink({ session, label }: { session: CheckoutSession; label?: string }) {
  const href = safeReturnUrl(session.returnUrl);
  if (!href) return null;
  return (
    <a
      href={href}
      className="mt-6 inline-flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-surface-2 text-[14px] font-semibold text-ink ring-1 ring-inset ring-line transition-colors hover:bg-surface-3"
    >
      {label ?? `Return to ${session.merchant.name}`} <ArrowRight className="h-4 w-4" />
    </a>
  );
}

function Outcome({ icon, title, body, session }: { icon: ReactNode; title: string; body: string; session: CheckoutSession }) {
  return (
    <div className="flex flex-col items-center text-center">
      {icon}
      <h1 className="mt-5 text-[18px] font-semibold">{title}</h1>
      <p className="mt-1.5 max-w-[340px] text-[13.5px] leading-relaxed text-ink-3">{body}</p>
      <ReturnLink session={session} />
    </div>
  );
}

function Succeeded({ session, amount }: { session: CheckoutSession; amount: string }) {
  const reduceMotion = useReducedMotion();
  const returnUrl = safeReturnUrl(session.returnUrl);
  const [secondsLeft, setSecondsLeft] = useState<number | null>(returnUrl ? RETURN_DELAY_S : null);

  useEffect(() => {
    if (secondsLeft === null || !returnUrl) return;
    if (secondsLeft <= 0) {
      window.location.assign(returnUrl);
      return;
    }
    const id = window.setTimeout(() => setSecondsLeft((v) => (v === null ? null : v - 1)), 1000);
    return () => window.clearTimeout(id);
  }, [secondsLeft, returnUrl]);

  return (
    <div className="flex flex-col items-center text-center">
      <div className="relative">
        {!reduceMotion &&
          [0, 1].map((i) => (
            <motion.span
              key={i}
              className="absolute inset-0 rounded-full bg-good/25"
              initial={{ scale: 1, opacity: 0.6 }}
              animate={{ scale: 2.2, opacity: 0 }}
              transition={{ delay: 0.35 + i * 0.35, duration: 1.1, ease: 'easeOut' }}
            />
          ))}
        <motion.div
          initial={reduceMotion ? false : { scale: 0.4, opacity: 0 }}
          animate={{ scale: 1, opacity: 1 }}
          transition={{ type: 'spring', stiffness: 320, damping: 18 }}
          className="relative flex h-16 w-16 items-center justify-center rounded-full bg-good text-white shadow-[0_8px_24px_-8px_rgb(var(--good)/0.7)]"
        >
          <svg viewBox="0 0 24 24" className="h-8 w-8" fill="none" stroke="currentColor" strokeWidth={3} strokeLinecap="round" strokeLinejoin="round">
            <motion.path d="M5 12.5l4.5 4.5L19 7.5" initial={reduceMotion ? false : { pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ delay: 0.2, duration: 0.4, ease: 'easeOut' }} />
          </svg>
        </motion.div>
      </div>
      <h1 className="mt-6 text-[19px] font-semibold">Payment successful</h1>
      <p className="mt-1.5 text-[13.5px] text-ink-3">
        {amount} paid to {session.merchant.name}
        {session.succeededAt ? ` on ${formatDateTime(session.succeededAt)}` : ''}.
      </p>
      {session.connectorName && <p className="mt-1 text-[12.5px] text-ink-3">Processed by {session.connectorName}. Keep the reference below for your records.</p>}
      <ReturnLink session={session} />
      {secondsLeft !== null && (
        <div className="mt-3 text-[12.5px] text-ink-3" aria-live="polite">
          Taking you back in {secondsLeft}s ·{' '}
          <button onClick={() => setSecondsLeft(null)} className="font-medium text-ink-2 hover:underline">
            Stay here
          </button>
        </div>
      )}
    </div>
  );
}

function StateCard({ icon, title, body, action, tone }: { icon: ReactNode; title: string; body: string; action?: ReactNode; tone: 'bad' }) {
  return (
    <motion.div initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} className="rounded-2xl bg-surface p-8 text-center shadow-pop ring-1 ring-line">
      <div className={clsx('mx-auto flex h-14 w-14 items-center justify-center rounded-full [&>svg]:h-6 [&>svg]:w-6', tone === 'bad' && 'bg-bad/10 text-bad')}>{icon}</div>
      <h1 className="mt-5 text-[18px] font-semibold">{title}</h1>
      <p className="mx-auto mt-2 max-w-[340px] text-[13.5px] leading-relaxed text-ink-3">{body}</p>
      {action && <div className="mt-6">{action}</div>}
      <div className="mt-8 inline-flex items-center gap-1.5 text-[12px] text-ink-3">
        <Lock className="h-3 w-3" /> Secured by <span className="font-medium text-ink-2">FluxPay</span>
      </div>
    </motion.div>
  );
}
