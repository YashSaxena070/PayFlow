import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../../lib/api';
import { useAuth } from '../../app/auth';
import { Callout, errorMessage, Spinner } from '../../components/ui/Feedback';
import { AuthLayout } from './AuthLayout';

type State = { kind: 'working' } | { kind: 'done' } | { kind: 'failed'; message: string };

export default function VerifyEmailPage() {
  const { status, reload } = useAuth();
  const [state, setState] = useState<State>({ kind: 'working' });
  const started = useRef(false);

  useEffect(() => {
    if (started.current) return;
    started.current = true;
    const token = new URLSearchParams(window.location.search).get('token') ?? '';
    // Keep the token out of the address bar, browser history and any Referer header.
    window.history.replaceState(null, '', window.location.pathname);
    if (!token) {
      setState({ kind: 'failed', message: 'This link is incomplete. Open the link from the email again.' });
      return;
    }
    api.auth
      .verifyEmail(token)
      .then(() => setState({ kind: 'done' }))
      .catch((e) => setState({ kind: 'failed', message: errorMessage(e) }));
  }, []);

  useEffect(() => {
    if (state.kind === 'done' && status === 'authenticated') void reload();
    // Only refresh once, when verification finishes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [state.kind]);

  const next = status === 'authenticated' ? '/dashboard' : '/login';
  return (
    <AuthLayout title="Confirm your email" subtitle="This keeps gateway keys and alerts tied to an address you control.">
      {state.kind === 'working' && (
        <div className="flex items-center gap-3 text-[14px] text-ink-3">
          <Spinner className="h-4 w-4" /> Confirming…
        </div>
      )}
      {state.kind === 'done' && (
        <Callout tone="good" title="Email confirmed">
          You're all set.{' '}
          <Link to={next} className="font-medium underline">
            {status === 'authenticated' ? 'Go to the dashboard' : 'Sign in'}
          </Link>
        </Callout>
      )}
      {state.kind === 'failed' && (
        <Callout tone="bad" title="We couldn't confirm your email">
          {state.message}{' '}
          {status === 'authenticated' ? 'Use “Resend email” on the dashboard to get a new link.' : <Link to="/login" className="font-medium underline">Sign in</Link>}
        </Callout>
      )}
    </AuthLayout>
  );
}
