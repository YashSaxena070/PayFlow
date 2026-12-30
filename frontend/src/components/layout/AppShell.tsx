import { Suspense, useEffect, useRef, useState, type MouseEvent } from 'react';
import { Navigate, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { createPortal } from 'react-dom';
import { AnimatePresence, motion } from 'framer-motion';
import { BookOpen, KeyRound, LogOut, Mail, Menu, Monitor, Moon, Search, Sun, X } from 'lucide-react';
import { api, apiDocsUrl } from '../../lib/api';
import { initials } from '../../lib/format';
import { modKey, useHotkey } from '../../lib/hooks';
import { useAuth, useSession } from '../../app/auth';
import { useTheme, type ThemePreference } from '../../app/theme';
import { Badge, Kbd } from '../ui/Badge';
import { Button, IconButton } from '../ui/Button';
import { Popover, MenuItem, MenuLabel, MenuSeparator } from '../ui/Menu';
import { Spinner } from '../ui/Feedback';
import { useToast } from '../../app/toast';
import { Logo } from '../ui/Brand';
import { Sidebar } from './Sidebar';
import { CommandPalette } from './CommandPalette';

export function RequireAuth({ children }: { children: React.ReactNode }) {
  const { status, reload } = useAuth();
  const location = useLocation();
  if (status === 'loading') return <FullScreenLoader />;
  if (status === 'unreachable') {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center gap-4 px-6 text-center">
        <Logo />
        <h1 className="mt-4 text-[18px] font-semibold">Can’t reach FluxPay right now</h1>
        <p className="max-w-sm text-[14px] text-ink-3">The API isn’t responding. Your session is kept; try again in a moment.</p>
        <button onClick={() => void reload()} className="mt-1 text-[14px] font-medium text-accent-text hover:underline">
          Try again
        </button>
      </div>
    );
  }
  if (status === 'anonymous') {
    const next = location.pathname + location.search;
    return <Navigate to={`/login?next=${encodeURIComponent(next)}`} replace />;
  }
  return <>{children}</>;
}

export function FullScreenLoader() {
  return (
    <div className="flex min-h-screen items-center justify-center">
      <motion.div initial={{ opacity: 0, scale: 0.9 }} animate={{ opacity: 1, scale: 1 }} transition={{ delay: 0.15 }} className="flex flex-col items-center gap-4 text-ink-3">
        <Logo />
        <Spinner className="h-5 w-5" />
      </motion.div>
    </div>
  );
}

/** Shown inside the shell while a page's code loads, so the navigation stays in place. */
function PageLoader() {
  return (
    <div className="flex min-h-[50vh] items-center justify-center text-ink-3" aria-busy="true" aria-label="Loading">
      <Spinner className="h-5 w-5" />
    </div>
  );
}

export function AppShell() {
  const location = useLocation();
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [mobileNav, setMobileNav] = useState(false);
  useHotkey('mod+k', () => setPaletteOpen((open) => !open));
  useHotkey('/', () => setPaletteOpen(true));

  useEffect(() => setMobileNav(false), [location.pathname]);

  return (
    <div className="min-h-screen bg-bg">
      <aside className="fixed inset-y-0 left-0 z-30 hidden w-[248px] border-r border-line bg-bg lg:block">
        <Sidebar />
      </aside>

      {createPortal(
        <AnimatePresence>
          {mobileNav && (
            <div className="fixed inset-0 z-50 lg:hidden">
              <motion.div className="absolute inset-0 bg-[rgb(10_10_14/0.4)]" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} onClick={() => setMobileNav(false)} />
              <motion.aside
                initial={{ x: '-100%' }}
                animate={{ x: 0 }}
                exit={{ x: '-100%' }}
                transition={{ type: 'spring', stiffness: 400, damping: 40 }}
                className="relative h-full w-[272px] border-r border-line bg-bg shadow-pop"
              >
                <button onClick={() => setMobileNav(false)} className="absolute right-3 top-4 z-10 inline-flex h-8 w-8 items-center justify-center rounded-lg text-ink-3 hover:bg-surface-3" aria-label="Close menu">
                  <X className="h-4 w-4" />
                </button>
                <Sidebar onNavigate={() => setMobileNav(false)} layoutId="sidebar-active-mobile" />
              </motion.aside>
            </div>
          )}
        </AnimatePresence>,
        document.body,
      )}

      <div className="lg:pl-[248px]">
        <Topbar onOpenPalette={() => setPaletteOpen(true)} onOpenNav={() => setMobileNav(true)} />
        <main className="mx-auto w-full max-w-[1280px] px-4 pb-16 pt-6 sm:px-6 lg:px-8">
          <VerifyEmailBanner />
          <motion.div key={location.pathname.split('/').slice(0, 3).join('/')} initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.32, ease: [0.16, 1, 0.3, 1] }}>
            <Suspense fallback={<PageLoader />}>
              <Outlet />
            </Suspense>
          </motion.div>
        </main>
      </div>

      <CommandPalette open={paletteOpen} onClose={() => setPaletteOpen(false)} />
    </div>
  );
}

function Topbar({ onOpenPalette, onOpenNav }: { onOpenPalette: () => void; onOpenNav: () => void }) {
  const session = useSession();
  const live = session.environment.toLowerCase() === 'live' || session.environment.toLowerCase() === 'production';

  return (
    <header className="sticky top-0 z-20 border-b border-line bg-bg/80 backdrop-blur-xl supports-[backdrop-filter]:bg-bg/70">
      <div className="mx-auto flex h-14 w-full max-w-[1280px] items-center gap-3 px-4 sm:px-6 lg:px-8">
        <IconButton label="Open menu" onClick={onOpenNav} className="lg:hidden">
          <Menu className="h-[18px] w-[18px]" />
        </IconButton>
        <button
          type="button"
          onClick={onOpenPalette}
          className="group flex h-9 w-full max-w-[420px] items-center gap-2.5 rounded-lg bg-surface px-3 text-[13.5px] text-ink-3 shadow-card transition-colors hover:text-ink-2"
        >
          <Search className="h-4 w-4" />
          <span className="flex-1 truncate text-left">Search or jump to…</span>
          <span className="hidden items-center gap-1 sm:flex">
            <Kbd>{modKey}</Kbd>
            <Kbd>K</Kbd>
          </span>
        </button>
        <div className="ml-auto flex items-center gap-1.5">
          <Badge tone={live ? 'good' : 'warn'} className="hidden sm:inline-flex" icon={<span className={live ? 'h-1.5 w-1.5 rounded-full bg-good' : 'h-1.5 w-1.5 rounded-full bg-warn'} />}>
            {live ? 'Live' : `${session.environment.charAt(0).toUpperCase()}${session.environment.slice(1).toLowerCase()}`}
          </Badge>
          <ThemeMenu />
          <a href={apiDocsUrl} target="_blank" rel="noopener noreferrer" className="hidden h-9 w-9 items-center justify-center rounded-lg text-ink-2 hover:bg-surface-3 hover:text-ink sm:inline-flex" title="API reference" aria-label="API reference">
            <BookOpen className="h-[18px] w-[18px]" />
          </a>
          <UserMenu />
        </div>
      </div>
    </header>
  );
}

function ThemeMenu() {
  const { preference, resolved, setPreference } = useTheme();
  const options: { value: ThemePreference; label: string; icon: React.ReactNode }[] = [
    { value: 'light', label: 'Light', icon: <Sun /> },
    { value: 'dark', label: 'Dark', icon: <Moon /> },
    { value: 'system', label: 'System', icon: <Monitor /> },
  ];
  const origin = useRef({ x: window.innerWidth - 80, y: 28 });
  return (
    <Popover
      trigger={({ toggle }) => (
        <IconButton
          label="Theme"
          onClick={(event: MouseEvent<HTMLButtonElement>) => {
            const rect = event.currentTarget.getBoundingClientRect();
            origin.current = { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 };
            toggle();
          }}
        >
          <AnimatePresence mode="wait" initial={false}>
            <motion.span key={resolved} initial={{ rotate: -90, opacity: 0, scale: 0.6 }} animate={{ rotate: 0, opacity: 1, scale: 1 }} exit={{ rotate: 90, opacity: 0, scale: 0.6 }} transition={{ duration: 0.2 }}>
              {resolved === 'dark' ? <Moon className="h-[18px] w-[18px]" /> : <Sun className="h-[18px] w-[18px]" />}
            </motion.span>
          </AnimatePresence>
        </IconButton>
      )}
      panelClassName="w-[180px]"
    >
      {(close) => (
        <>
          <MenuLabel>Appearance</MenuLabel>
          {options.map((option) => (
            <MenuItem
              key={option.value}
              icon={option.icon}
              active={preference === option.value}
              onClick={() => {
                close();
                setPreference(option.value, origin.current);
              }}
            >
              {option.label}
            </MenuItem>
          ))}
        </>
      )}
    </Popover>
  );
}

function UserMenu() {
  const session = useSession();
  const { logout, can } = useAuth();
  const navigate = useNavigate();
  return (
    <Popover
      trigger={({ toggle, open }) => (
        <button
          type="button"
          onClick={toggle}
          aria-expanded={open}
          aria-label="Account menu"
          className="ml-1 flex h-9 w-9 items-center justify-center rounded-full bg-gradient-to-br from-[#8b7dff] to-[#4a3ae0] text-[12px] font-semibold text-white shadow-[0_0_0_2px_rgb(var(--bg)),0_0_0_3px_rgb(var(--line-strong))] transition-transform hover:scale-105"
        >
          {initials(session.user.fullName || session.user.email)}
        </button>
      )}
      panelClassName="w-[260px]"
    >
      {(close) => (
        <>
          <div className="px-2.5 pb-2 pt-2">
            <div className="truncate text-[13.5px] font-semibold">{session.user.fullName}</div>
            <div className="truncate text-[12.5px] text-ink-3">{session.user.email}</div>
          </div>
          <MenuSeparator />
          <MenuItem
            icon={<KeyRound />}
            onClick={() => {
              close();
              navigate('/settings/security');
            }}
          >
            Password & security
          </MenuItem>
          {can('developers:manage') && (
            <MenuItem
              icon={<BookOpen />}
              onClick={() => {
                close();
                navigate('/developers/api-keys');
              }}
            >
              Developer settings
            </MenuItem>
          )}
          <MenuSeparator />
          <MenuItem
            icon={<LogOut />}
            danger
            onClick={() => {
              close();
              logout();
            }}
          >
            Sign out
          </MenuItem>
        </>
      )}
    </Popover>
  );
}

function VerifyEmailBanner() {
  const session = useSession();
  const toast = useToast();
  const [sending, setSending] = useState(false);
  if (!session.user.emailVerificationRequired || session.user.emailVerified) return null;
  return (
    <div className="mb-6 flex flex-wrap items-center gap-3 rounded-xl bg-warn/[0.10] px-4 py-3 text-[13px] text-warn-text ring-1 ring-inset ring-warn/25">
      <Mail className="h-4 w-4 shrink-0" />
      <div className="min-w-0 flex-1">
        <span className="font-semibold">Confirm your email.</span> We sent a link to {session.user.email}. Until you open it, you can't add gateway keys or API keys.
      </div>
      <Button
        size="sm"
        loading={sending}
        onClick={async () => {
          setSending(true);
          try {
            await api.auth.resendVerification();
            toast.success('Email sent', `Check ${session.user.email}.`);
          } catch (e) {
            toast.error(e, 'Could not send the email');
          } finally {
            setSending(false);
          }
        }}
      >
        Resend email
      </Button>
    </div>
  );
}
