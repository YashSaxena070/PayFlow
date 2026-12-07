import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { CircleAlert, CircleCheck, Info, X } from 'lucide-react';
import { isApiError } from '../lib/api';

type ToastTone = 'success' | 'error' | 'info';

interface ToastItem {
  id: number;
  tone: ToastTone;
  title: string;
  description?: string;
  reference?: string;
  duration: number;
}

interface ToastApi {
  success: (title: string, description?: string) => void;
  info: (title: string, description?: string) => void;
  /** Shows an error; API errors include their message, details and request ID. */
  error: (error: unknown, fallbackTitle?: string) => void;
}

const ToastContext = createContext<ToastApi | null>(null);

const ICONS = { success: CircleCheck, error: CircleAlert, info: Info };
const ICON_CLASS = { success: 'text-good-text', error: 'text-bad-text', info: 'text-info-text' };
const BAR_CLASS = { success: 'bg-good', error: 'bg-bad', info: 'bg-info' };

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const nextId = useRef(1);

  const dismiss = useCallback((id: number) => setToasts((all) => all.filter((t) => t.id !== id)), []);

  const push = useCallback((toast: Omit<ToastItem, 'id'>) => {
    const id = nextId.current++;
    setToasts((all) => [...all.slice(-3), { ...toast, id }]);
  }, []);

  const api = useMemo<ToastApi>(
    () => ({
      success: (title, description) => push({ tone: 'success', title, description, duration: 4500 }),
      info: (title, description) => push({ tone: 'info', title, description, duration: 5000 }),
      error: (error, fallbackTitle = 'Something went wrong') => {
        if (isApiError(error)) {
          push({
            tone: 'error',
            title: error.message || fallbackTitle,
            description: error.details.length ? error.details.join(' ') : undefined,
            reference: error.correlationId,
            duration: 8000,
          });
        } else {
          push({ tone: 'error', title: error instanceof Error && error.message ? error.message : fallbackTitle, duration: 7000 });
        }
      },
    }),
    [push],
  );

  return (
    <ToastContext.Provider value={api}>
      {children}
      {createPortal(
        <div className="pointer-events-none fixed bottom-0 right-0 z-[80] flex w-full flex-col items-end gap-2 p-4 sm:max-w-[400px]" aria-live="polite">
          <AnimatePresence initial={false}>
            {toasts.map((toast) => (
              <Toast key={toast.id} toast={toast} onDismiss={() => dismiss(toast.id)} />
            ))}
          </AnimatePresence>
        </div>,
        document.body,
      )}
    </ToastContext.Provider>
  );
}

function Toast({ toast, onDismiss }: { toast: ToastItem; onDismiss: () => void }) {
  const [paused, setPaused] = useState(false);
  const remaining = useRef(toast.duration);
  const startedAt = useRef(Date.now());

  useEffect(() => {
    if (paused) return;
    startedAt.current = Date.now();
    const id = window.setTimeout(onDismiss, remaining.current);
    return () => {
      window.clearTimeout(id);
      remaining.current -= Date.now() - startedAt.current;
    };
  }, [paused, onDismiss]);

  const Icon = ICONS[toast.tone];
  return (
    <motion.div
      layout
      initial={{ opacity: 0, y: 24, scale: 0.96 }}
      animate={{ opacity: 1, y: 0, scale: 1 }}
      exit={{ opacity: 0, x: 60, scale: 0.96, transition: { duration: 0.18 } }}
      transition={{ type: 'spring', stiffness: 420, damping: 32 }}
      onMouseEnter={() => setPaused(true)}
      onMouseLeave={() => setPaused(false)}
      role={toast.tone === 'error' ? 'alert' : 'status'}
      className="pointer-events-auto relative w-full overflow-hidden rounded-xl bg-surface shadow-pop"
    >
      <div className="flex items-start gap-3 py-3 pl-3.5 pr-2">
        <Icon className={clsx('mt-0.5 h-[18px] w-[18px] shrink-0', ICON_CLASS[toast.tone])} />
        <div className="min-w-0 flex-1">
          <div className="text-[13.5px] font-semibold leading-snug text-ink">{toast.title}</div>
          {toast.description && <div className="mt-0.5 text-[13px] leading-relaxed text-ink-3">{toast.description}</div>}
          {toast.reference && <div className="mt-1 font-mono text-[11px] text-ink-3">Request {toast.reference}</div>}
        </div>
        <button type="button" onClick={onDismiss} className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-md text-ink-3 hover:bg-surface-3 hover:text-ink" aria-label="Dismiss">
          <X className="h-3.5 w-3.5" />
        </button>
      </div>
      <div
        className={clsx('absolute bottom-0 left-0 h-[2px] w-full origin-left opacity-50', BAR_CLASS[toast.tone])}
        style={{ animation: `toast-progress ${toast.duration}ms linear forwards`, animationPlayState: paused ? 'paused' : 'running' }}
      />
    </motion.div>
  );
}

export function useToast(): ToastApi {
  const context = useContext(ToastContext);
  if (!context) throw new Error('useToast must be used inside ToastProvider');
  return context;
}
