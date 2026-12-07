import { useEffect, useId, useRef, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import clsx from 'clsx';
import { AnimatePresence, motion } from 'framer-motion';
import { X } from 'lucide-react';

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

let openLayers = 0;

/** Scroll lock, Escape to close, focus trap and focus restore for an open dialog. */
function useDialog(open: boolean, onClose: () => void, panel: React.RefObject<HTMLElement>, dismissible: boolean) {
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    if (!open) return;
    const previouslyFocused = document.activeElement as HTMLElement | null;
    openLayers += 1;
    document.body.style.overflow = 'hidden';

    const focusFirst = window.setTimeout(() => {
      const root = panel.current;
      if (!root) return;
      const preferred = root.querySelector<HTMLElement>('[data-autofocus]') ?? root.querySelector<HTMLElement>('input:not([type="hidden"]):not([disabled]), textarea, select');
      (preferred ?? root).focus({ preventScroll: true });
    }, 30);

    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && dismissible) {
        event.stopPropagation();
        onCloseRef.current();
        return;
      }
      if (event.key !== 'Tab' || !panel.current) return;
      const items = Array.from(panel.current.querySelectorAll<HTMLElement>(FOCUSABLE)).filter((el) => el.offsetParent !== null);
      if (items.length === 0) return;
      const first = items[0];
      const last = items[items.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    document.addEventListener('keydown', onKey);
    return () => {
      window.clearTimeout(focusFirst);
      document.removeEventListener('keydown', onKey);
      openLayers -= 1;
      if (openLayers === 0) document.body.style.overflow = '';
      previouslyFocused?.focus?.({ preventScroll: true });
    };
  }, [open, dismissible, panel]);
}

const MODAL_SIZES = { sm: 'max-w-md', md: 'max-w-lg', lg: 'max-w-2xl', xl: 'max-w-4xl' };

export function Modal({
  open,
  onClose,
  title,
  description,
  children,
  footer,
  size = 'md',
  dismissible = true,
  icon,
}: {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  description?: ReactNode;
  children?: ReactNode;
  footer?: ReactNode;
  size?: keyof typeof MODAL_SIZES;
  dismissible?: boolean;
  icon?: ReactNode;
}) {
  const panel = useRef<HTMLDivElement>(null);
  const titleId = useId();
  useDialog(open, onClose, panel, dismissible);

  return createPortal(
    <AnimatePresence>
      {open && (
        <div className="fixed inset-0 z-[60] flex items-end justify-center p-0 sm:items-center sm:p-6">
          <motion.div
            className="absolute inset-0 bg-[rgb(10_10_14/0.45)] backdrop-blur-[3px]"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2 }}
            onClick={dismissible ? onClose : undefined}
          />
          <motion.div
            ref={panel}
            role="dialog"
            aria-modal="true"
            aria-labelledby={titleId}
            tabIndex={-1}
            initial={{ opacity: 0, y: 24, scale: 0.97 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 12, scale: 0.98 }}
            transition={{ type: 'spring', stiffness: 420, damping: 34 }}
            className={clsx(
              'relative flex max-h-[92vh] w-full flex-col overflow-hidden rounded-t-2xl bg-surface shadow-pop outline-none sm:rounded-2xl',
              MODAL_SIZES[size],
            )}
          >
            <div className="flex items-start gap-3 px-6 pb-2 pt-5">
              {icon && <div className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-accent/10 text-accent-text [&>svg]:h-[18px] [&>svg]:w-[18px]">{icon}</div>}
              <div className="min-w-0 flex-1">
                <h2 id={titleId} className="text-[16px] font-semibold text-ink">
                  {title}
                </h2>
                {description && <p className="mt-1 text-[13.5px] leading-relaxed text-ink-3">{description}</p>}
              </div>
              {dismissible && (
                <button type="button" onClick={onClose} className="-mr-2 -mt-1 inline-flex h-8 w-8 items-center justify-center rounded-lg text-ink-3 hover:bg-surface-3 hover:text-ink" aria-label="Close">
                  <X className="h-4 w-4" />
                </button>
              )}
            </div>
            {children && <div className="min-h-0 flex-1 overflow-y-auto px-6 py-3">{children}</div>}
            {footer && <div className="flex flex-wrap items-center justify-end gap-2 border-t border-line bg-surface-2 px-6 py-3.5">{footer}</div>}
          </motion.div>
        </div>
      )}
    </AnimatePresence>,
    document.body,
  );
}

const DRAWER_WIDTHS = { md: 'max-w-md', lg: 'max-w-xl', xl: 'max-w-3xl' };

export function Drawer({
  open,
  onClose,
  title,
  description,
  children,
  footer,
  width = 'lg',
  headerExtra,
}: {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  description?: ReactNode;
  children?: ReactNode;
  footer?: ReactNode;
  width?: keyof typeof DRAWER_WIDTHS;
  headerExtra?: ReactNode;
}) {
  const panel = useRef<HTMLDivElement>(null);
  const titleId = useId();
  useDialog(open, onClose, panel, true);

  return createPortal(
    <AnimatePresence>
      {open && (
        <div className="fixed inset-0 z-[55] flex justify-end">
          <motion.div
            className="absolute inset-0 bg-[rgb(10_10_14/0.35)] backdrop-blur-[2px]"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2 }}
            onClick={onClose}
          />
          <motion.aside
            ref={panel}
            role="dialog"
            aria-modal="true"
            aria-labelledby={titleId}
            tabIndex={-1}
            initial={{ x: '100%', opacity: 0.6 }}
            animate={{ x: 0, opacity: 1 }}
            exit={{ x: '100%', opacity: 0.6 }}
            transition={{ type: 'spring', stiffness: 380, damping: 40 }}
            className={clsx('relative flex h-full w-full flex-col bg-surface shadow-pop outline-none', DRAWER_WIDTHS[width])}
          >
            <div className="flex items-start gap-3 border-b border-line px-6 py-4">
              <div className="min-w-0 flex-1">
                <h2 id={titleId} className="text-[16px] font-semibold text-ink">
                  {title}
                </h2>
                {description && <p className="mt-1 text-[13px] leading-relaxed text-ink-3">{description}</p>}
              </div>
              {headerExtra}
              <button type="button" onClick={onClose} className="-mr-2 inline-flex h-8 w-8 items-center justify-center rounded-lg text-ink-3 hover:bg-surface-3 hover:text-ink" aria-label="Close">
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="min-h-0 flex-1 overflow-y-auto px-6 py-5">{children}</div>
            {footer && <div className="flex flex-wrap items-center justify-end gap-2 border-t border-line bg-surface-2 px-6 py-3.5">{footer}</div>}
          </motion.aside>
        </div>
      )}
    </AnimatePresence>,
    document.body,
  );
}
