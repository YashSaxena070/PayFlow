import { Link, useLocation } from 'react-router-dom';
import { motion } from 'framer-motion';
import { ArrowLeft } from 'lucide-react';
import { useAuth } from '../app/auth';
import { Logo } from '../components/ui/Brand';
import { buttonClass } from '../components/ui/Button';

export default function NotFoundPage() {
  const { status } = useAuth();
  const location = useLocation();
  const signedIn = status === 'authenticated';
  return (
    <div className="relative flex min-h-screen flex-col items-center justify-center overflow-hidden bg-bg px-6 text-center">
      <div aria-hidden="true" className="bg-grid mask-radial pointer-events-none absolute inset-0 opacity-50" />
      <Link to="/" className="absolute left-6 top-6 rounded-lg" aria-label="FluxPay home">
        <Logo />
      </Link>
      <motion.div initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.5, ease: [0.16, 1, 0.3, 1] }} className="relative">
        <div className="animate-gradient-pan bg-[linear-gradient(90deg,rgb(var(--accent)),#c026d3,#0ea5e9,rgb(var(--accent)))] bg-[length:300%_100%] bg-clip-text text-[96px] font-semibold leading-none tracking-[-0.05em] text-transparent sm:text-[128px]">
          404
        </div>
        <h1 className="mt-4 text-[20px] font-semibold">This page took a different route</h1>
        <p className="mx-auto mt-2 max-w-sm text-[14px] leading-relaxed text-ink-3">
          Nothing lives at <span className="break-all font-mono text-[13px] text-ink-2">{location.pathname}</span>. Check the address, or head back.
        </p>
        <div className="mt-8 flex flex-wrap justify-center gap-3">
          <Link to={signedIn ? '/dashboard' : '/'} className={buttonClass('primary', 'md')}>
            <ArrowLeft className="h-4 w-4" /> {signedIn ? 'Back to the dashboard' : 'Back to the homepage'}
          </Link>
        </div>
      </motion.div>
    </div>
  );
}
