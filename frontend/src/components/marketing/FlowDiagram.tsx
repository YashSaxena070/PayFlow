import { useEffect, useId, useState } from 'react';
import clsx from 'clsx';
import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import { connectorBrand } from '../../lib/meta';

const GATEWAYS = ['stripe', 'razorpay', 'cashfree', 'payu', 'adyen'];
/** Illustrative traffic split (share of packets per gateway while all are healthy). */
const WEIGHTS = [4, 3, 2, 1, 1];

const W = 720;
const H = 420;
const SOURCE = { x: 92, y: 210 };
const HUB = { x: 330, y: 210 };
const GATE_X = 560;
const gateY = (i: number) => 66 + i * 72;

function routePath(i: number) {
  const y = gateY(i);
  return `M${HUB.x + 46},${HUB.y} C${HUB.x + 130},${HUB.y} ${GATE_X - 120},${y} ${GATE_X},${y}`;
}

/**
 * An illustration of orchestration: payments flow from checkout into FluxPay and out to gateways. Every few seconds
 * one gateway trips its circuit breaker and its traffic shifts to the others, then it recovers.
 */
export function FlowDiagram({ className, compact = false }: { className?: string; compact?: boolean }) {
  const reduce = useReducedMotion();
  const id = useId().replace(/:/g, '');
  const [down, setDown] = useState<number | null>(null);

  useEffect(() => {
    if (reduce) return;
    let step = 0;
    const timer = window.setInterval(() => {
      step += 1;
      setDown(step % 3 === 1 ? 1 + (Math.floor(step / 3) % 3) : null);
    }, 3200);
    return () => window.clearInterval(timer);
  }, [reduce]);

  const healthy = GATEWAYS.map((_, i) => i !== down);
  const packets: { route: number; delay: number }[] = [];
  WEIGHTS.forEach((weight, route) => {
    if (!healthy[route]) return;
    for (let k = 0; k < weight; k++) packets.push({ route, delay: (k / weight) * 2.4 + route * 0.37 });
  });

  return (
    <div className={clsx('relative', className)}>
      <svg viewBox={`0 0 ${W} ${H}`} className="h-auto w-full" role="img" aria-label="Illustration: FluxPay sends each payment to a healthy gateway and moves traffic away from one that fails.">
        <defs>
          <linearGradient id={`hub-${id}`} x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor="#8b7dff" />
            <stop offset="1" stopColor="#4a3ae0" />
          </linearGradient>
          <radialGradient id={`glow-${id}`}>
            <stop offset="0" stopColor="#6d5efc" stopOpacity="0.45" />
            <stop offset="1" stopColor="#6d5efc" stopOpacity="0" />
          </radialGradient>
          <path id={`in-${id}`} d={`M${SOURCE.x + 62},${SOURCE.y} L${HUB.x - 46},${HUB.y}`} />
          {GATEWAYS.map((_, i) => (
            <path key={i} id={`route-${id}-${i}`} d={routePath(i)} />
          ))}
        </defs>

        <circle cx={HUB.x} cy={HUB.y} r={120} fill={`url(#glow-${id})`} />

        {/* wires */}
        <line x1={SOURCE.x + 62} y1={SOURCE.y} x2={HUB.x - 46} y2={HUB.y} stroke="rgb(var(--line-strong))" strokeWidth={1.5} />
        {GATEWAYS.map((code, i) => (
          <motion.path
            key={code}
            d={routePath(i)}
            fill="none"
            strokeWidth={1.5}
            initial={false}
            animate={{ stroke: healthy[i] ? 'rgb(var(--line-strong))' : 'rgb(220 60 61 / 0.55)', strokeDasharray: healthy[i] ? '0 0' : '5 6' }}
            transition={{ duration: 0.4 }}
          />
        ))}

        {/* packets */}
        {!reduce && (
          <g>
            {[0, 0.8, 1.6].map((delay) => (
              <circle key={`in-${delay}`} r={4} fill="#8b7dff">
                <animateMotion dur="0.8s" begin={`${delay}s`} repeatCount="indefinite">
                  <mpath href={`#in-${id}`} xlinkHref={`#in-${id}`} />
                </animateMotion>
              </circle>
            ))}
            {packets.map((packet) => (
              <circle key={`${packet.route}-${packet.delay}-${down}`} r={3.5} fill={connectorBrand(GATEWAYS[packet.route]).bg} stroke="rgb(var(--surface))" strokeWidth={1.5}>
                <animateMotion dur="1.2s" begin={`${packet.delay}s`} repeatCount="indefinite" keyPoints="0;1" keyTimes="0;1" calcMode="spline" keySplines="0.4 0 0.2 1">
                  <mpath href={`#route-${id}-${packet.route}`} xlinkHref={`#route-${id}-${packet.route}`} />
                </animateMotion>
              </circle>
            ))}
          </g>
        )}

        {/* source node */}
        <g transform={`translate(${SOURCE.x - 62},${SOURCE.y - 34})`}>
          <rect width={124} height={68} rx={14} fill="rgb(var(--surface))" stroke="rgb(var(--line))" />
          <rect x={14} y={16} width={36} height={36} rx={9} fill="rgb(var(--surface-3))" />
          <path d="M23 30h18M23 36h12" stroke="rgb(var(--ink-3))" strokeWidth={2.4} strokeLinecap="round" />
          <text x={60} y={31} className="fill-ink text-[13px] font-semibold">Checkout</text>
          <text x={60} y={48} className="fill-ink-3 text-[11px]">your app</text>
        </g>

        {/* hub */}
        <g>
          {!reduce && (
            <>
              <circle cx={HUB.x} cy={HUB.y} r={46} fill="none" stroke="#6d5efc" strokeOpacity={0.35}>
                <animate attributeName="r" values="46;78" dur="2.4s" repeatCount="indefinite" />
                <animate attributeName="stroke-opacity" values="0.35;0" dur="2.4s" repeatCount="indefinite" />
              </circle>
              <circle cx={HUB.x} cy={HUB.y} r={46} fill="none" stroke="#6d5efc" strokeOpacity={0.35}>
                <animate attributeName="r" values="46;78" dur="2.4s" begin="1.2s" repeatCount="indefinite" />
                <animate attributeName="stroke-opacity" values="0.35;0" dur="2.4s" begin="1.2s" repeatCount="indefinite" />
              </circle>
            </>
          )}
          <rect x={HUB.x - 46} y={HUB.y - 46} width={92} height={92} rx={24} fill={`url(#hub-${id})`} />
          <path
            d={`M${HUB.x - 20},${HUB.y}h10c7 0 9.5-13 17.5-13h6M${HUB.x - 10},${HUB.y}c7 0 9.5 13 17.5 13h6M${HUB.x - 10},${HUB.y}h23.5`}
            fill="none"
            stroke="#fff"
            strokeWidth={4.5}
            strokeLinecap="round"
          />
          <circle cx={HUB.x - 20} cy={HUB.y} r={4.6} fill="#fff" />
          <text x={HUB.x} y={HUB.y + 70} textAnchor="middle" className="fill-ink text-[13px] font-semibold">FluxPay router</text>
        </g>

        {/* gateways */}
        {GATEWAYS.map((code, i) => {
          const brand = connectorBrand(code);
          const ok = healthy[i];
          return (
            <g key={code} transform={`translate(${GATE_X},${gateY(i) - 24})`}>
              <motion.rect
                width={146}
                height={48}
                rx={12}
                fill="rgb(var(--surface))"
                initial={false}
                animate={{ stroke: ok ? 'rgb(var(--line))' : 'rgb(220 60 61 / 0.7)' }}
                strokeWidth={1}
              />
              <rect x={10} y={11} width={26} height={26} rx={7} fill={brand.bg} />
              <text x={23} y={29} textAnchor="middle" fill={brand.fg} className="text-[13px] font-bold">
                {brand.glyph}
              </text>
              <text x={46} y={22} className="fill-ink text-[12.5px] font-semibold">{brand.name}</text>
              <circle cx={50} cy={34} r={3} fill={ok ? '#0aac23' : '#dc3c3d'} />
              <text x={58} y={37.5} className={clsx('text-[10.5px]', ok ? 'fill-ink-3' : 'fill-bad-text')}>
                {ok ? 'Healthy' : 'Circuit open'}
              </text>
            </g>
          );
        })}
      </svg>

      {!compact && (
        <div className="pointer-events-none absolute left-1/2 top-[6%] -translate-x-[60%]">
          <AnimatePresence mode="wait">
            {down !== null && (
              <motion.div
                key={down}
                initial={{ opacity: 0, y: 6, scale: 0.96 }}
                animate={{ opacity: 1, y: 0, scale: 1 }}
                exit={{ opacity: 0, y: -6, scale: 0.96 }}
                className="flex items-center gap-2 rounded-full bg-surface px-3 py-1.5 text-[12px] font-medium text-ink shadow-pop"
              >
                <span className="h-1.5 w-1.5 rounded-full bg-bad" />
                {connectorBrand(GATEWAYS[down]).name} failing · rerouting
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      )}
    </div>
  );
}
