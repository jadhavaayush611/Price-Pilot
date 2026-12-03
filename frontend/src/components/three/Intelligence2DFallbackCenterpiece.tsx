import React, { useEffect, useState } from 'react';
import { Activity, Sparkles, TrendingDown } from 'lucide-react';
import type { ProductWithPrices } from '../../types';
import { formatPrice, getDisplayPrice, getSavedCurrency } from '../../currency';

export interface Intelligence2DFallbackCenterpieceProps {
  products?: ProductWithPrices[];
  onSelectProduct?: (productId: string) => void;
  reducedMotion?: boolean;
  reason?: 'webgl-unavailable' | 'reduced-motion' | 'fallback';
}

function usePrefersReducedMotion(override?: boolean): boolean {
  const [prefersReduced, setPrefersReduced] = useState<boolean>(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return false;
    }
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  });

  useEffect(() => {
    if (override !== undefined || typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return;
    }
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const listener = (event: MediaQueryListEvent) => setPrefersReduced(event.matches);
    mq.addEventListener('change', listener);
    return () => mq.removeEventListener('change', listener);
  }, [override]);

  return override ?? prefersReduced;
}

export const Intelligence2DFallbackCenterpiece: React.FC<Intelligence2DFallbackCenterpieceProps> = ({
  products = [],
  onSelectProduct,
  reducedMotion,
  reason = 'fallback',
}) => {
  const isReducedMotion = usePrefersReducedMotion(reducedMotion);
  const currency = getSavedCurrency();
  const signalProducts = products.slice(0, 3);

  return (
    <section
      aria-label="Orbital Price Intelligence Hub"
      data-testid="intelligence-2d-centerpiece"
      data-reduced-motion={isReducedMotion ? 'true' : 'false'}
      data-render-reason={reason}
      className="relative w-full max-w-4xl mx-auto rounded-3xl border border-[var(--glass-border)] bg-[var(--glass-bg)] backdrop-blur-xl shadow-glass overflow-hidden px-6 py-8 sm:px-10 sm:py-10"
    >
      {/* Subtle deep-space radial backdrop */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-[radial-gradient(circle_at_50%_45%,rgba(0,240,255,0.12),rgba(99,102,241,0.08)_45%,transparent_72%)]"
      />

      <div className="relative z-10 flex flex-col items-center gap-6">
        <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full border border-cyan-500/30 bg-[var(--surface-accent)]/70 text-[11px] font-semibold tracking-wider uppercase text-[var(--accent-cyan)]">
          <Activity className="h-3.5 w-3.5" aria-hidden="true" />
          <span>Orbital Intelligence Hub</span>
        </div>

        {/* Concentric CSS orbital diagram */}
        <div className="relative flex items-center justify-center w-64 h-64 sm:w-80 sm:h-80">
          {/* Outer orbit ring */}
          <div
            aria-hidden="true"
            className={`absolute inset-0 rounded-full border border-cyan-400/25 ${
              isReducedMotion ? '' : 'animate-[spin_28s_linear_infinite]'
            }`}
          >
            <span className="absolute -top-1.5 left-1/2 -translate-x-1/2 h-3 w-3 rounded-full bg-[var(--accent-cyan)] shadow-glow-cyan" />
          </div>

          {/* Middle orbit ring */}
          <div
            aria-hidden="true"
            className={`absolute inset-6 sm:inset-8 rounded-full border border-indigo-400/30 ${
              isReducedMotion ? '' : 'animate-[spin_18s_linear_infinite_reverse]'
            }`}
          >
            <span className="absolute -bottom-1.5 left-1/2 -translate-x-1/2 h-2.5 w-2.5 rounded-full bg-[var(--accent-indigo)] shadow-glow-indigo" />
          </div>

          {/* Inner orbit ring */}
          <div
            aria-hidden="true"
            className={`absolute inset-14 sm:inset-16 rounded-full border border-purple-400/35 ${
              isReducedMotion ? '' : 'animate-[spin_12s_linear_infinite]'
            }`}
          >
            <span className="absolute top-1/2 -right-1 -translate-y-1/2 h-2 w-2 rounded-full bg-[var(--accent-violet)] shadow-glow-violet" />
          </div>

          {/* Core Intelligence Node */}
          <div className="relative z-10 flex flex-col items-center justify-center w-28 h-28 sm:w-32 sm:h-32 rounded-full border border-cyan-400/40 bg-[var(--surface-primary)]/90 shadow-glow-cyan text-center px-3">
            <Sparkles className="h-5 w-5 text-[var(--accent-cyan)] mb-1" aria-hidden="true" />
            <span className="text-[11px] font-bold tracking-widest uppercase text-[var(--text-primary)]">
              PricePilot
            </span>
            <span className="text-[10px] text-[var(--text-secondary)]">
              Beyond the Price
            </span>
          </div>
        </div>

        {/* Live Orbital Signal Pills (real trending products only; zero fabricated prices) */}
        {signalProducts.length > 0 && (
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 w-full">
            {signalProducts.map((product) => {
              const lowestUsd =
                product.prices && product.prices.length > 0
                  ? Math.min(...product.prices.map((p) => p.currentPrice))
                  : null;
              const displayPrice = lowestUsd !== null ? getDisplayPrice(lowestUsd, currency) : null;
              return (
                <button
                  key={product.id}
                  type="button"
                  onClick={() => onSelectProduct?.(product.id)}
                  className="flex items-center justify-between gap-3 px-4 py-3 rounded-2xl border border-[var(--glass-border)] bg-[var(--surface-primary)]/70 hover:border-cyan-400/40 hover:shadow-glow-cyan transition-all text-left cursor-pointer focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-cyan)]"
                >
                  <div className="min-w-0">
                    <p className="text-xs font-semibold text-[var(--text-primary)] truncate">
                      {product.name}
                    </p>
                    <p className="text-[11px] text-[var(--text-secondary)] truncate">
                      {product.category}
                    </p>
                  </div>
                  <div className="flex items-center gap-1 shrink-0 text-xs font-bold text-[var(--accent-cyan)]">
                    <TrendingDown className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>
                      {displayPrice !== null ? formatPrice(displayPrice, currency) : 'Track'}
                    </span>
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </div>
    </section>
  );
};

export default Intelligence2DFallbackCenterpiece;
