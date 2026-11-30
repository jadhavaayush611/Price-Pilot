import React, { useState } from 'react';
import { GlassPanel } from '../common/GlassPanel';
import { Sparkles, Activity, ShieldCheck } from 'lucide-react';

export interface PredictiveForecastShellProps {
  productName: string;
  currentPriceFormatted?: string;
  className?: string;
}

export const PredictiveForecastShell: React.FC<PredictiveForecastShellProps> = ({
  productName,
  currentPriceFormatted,
  className = '',
}) => {
  const [selectedHorizon, setSelectedHorizon] = useState<'7d' | '14d' | '30d'>('14d');

  return (
    <GlassPanel
      variant="default"
      className={`p-6 flex flex-col gap-5 border border-cyan-500/20 shadow-glow-cyan/20 ${className}`}
      aria-label="Predictive Price Trajectory Visual Shell"
    >
      {/* Shell Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
        <div className="flex items-center gap-3">
          <div className="p-2.5 rounded-xl bg-cyan-500/10 border border-cyan-500/30 text-cyan-400 shrink-0">
            <Sparkles className="w-5 h-5 animate-pulse" />
          </div>
          <div>
            <div className="flex items-center gap-2 flex-wrap">
              <h3 className="text-base font-bold text-[var(--color-foreground)] tracking-tight">
                Predictive Intelligence & Trajectory
              </h3>
              <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">
                WU-14 Shell
              </span>
            </div>
            <p className="text-xs text-[var(--color-muted-foreground)] mt-0.5">
              Atmospheric price forecasting container for {productName}
            </p>
          </div>
        </div>

        {/* Horizon Selector Pill Bar */}
        <div
          className="flex items-center p-1 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] gap-1 self-start sm:self-auto"
          role="tablist"
          aria-label="Forecast horizon selection"
        >
          {(['7d', '14d', '30d'] as const).map((h) => {
            const isSelected = selectedHorizon === h;
            const label = h === '7d' ? '7 Days' : h === '14d' ? '14 Days' : '30 Days';
            return (
              <button
                key={h}
                type="button"
                role="tab"
                aria-selected={isSelected}
                onClick={() => setSelectedHorizon(h)}
                className={`px-3 py-1 text-xs font-semibold rounded-lg transition-all cursor-pointer ${
                  isSelected
                    ? 'bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 shadow-xs'
                    : 'text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]'
                }`}
              >
                {label}
              </button>
            );
          })}
        </div>
      </div>

      {/* Visual Chart Frame (Static 2D SVG Grid Shell) */}
      <div className="relative h-56 sm:h-64 rounded-2xl bg-[var(--surface-muted)]/60 border border-[var(--border-subtle)] overflow-hidden flex flex-col justify-between p-4">
        {/* Ambient Grid Lines */}
        <svg
          className="absolute inset-0 w-full h-full opacity-30 pointer-events-none"
          xmlns="http://www.w3.org/2000/svg"
          preserveAspectRatio="none"
          viewBox="0 0 600 200"
        >
          {/* Horizontal guides */}
          <line x1="0" y1="50" x2="600" y2="50" stroke="rgba(255,255,255,0.08)" strokeDasharray="4 4" />
          <line x1="0" y1="100" x2="600" y2="100" stroke="rgba(255,255,255,0.08)" strokeDasharray="4 4" />
          <line x1="0" y1="150" x2="600" y2="150" stroke="rgba(255,255,255,0.08)" strokeDasharray="4 4" />

          {/* Vertical horizon markers */}
          <line x1="200" y1="0" x2="200" y2="200" stroke="rgba(255,255,255,0.06)" />
          <line x1="400" y1="0" x2="400" y2="200" stroke="rgba(255,255,255,0.06)" />
        </svg>

        {/* Top Info Bar */}
        <div className="relative z-10 flex items-center justify-between text-xs">
          <div className="flex items-center gap-2">
            <span className="h-2 w-2 rounded-full bg-cyan-400" />
            <span className="font-mono text-[11px] text-cyan-300">
              {`Current listed price: ${currentPriceFormatted || 'Price unavailable'}`}
            </span>
          </div>
          <span className="text-[10px] text-[var(--color-muted-foreground)] font-mono">
            {`Projection Horizon: ${selectedHorizon.toUpperCase()}`}
          </span>
        </div>

        {/* Central Informational Callout */}
        <div className="relative z-10 mx-auto max-w-md p-4 rounded-xl bg-[var(--surface-primary)]/80 border border-cyan-500/30 backdrop-blur-md text-center shadow-lg">
          <div className="flex items-center justify-center gap-1.5 text-xs font-bold text-cyan-300 uppercase tracking-wider mb-1">
            <Activity className="w-3.5 h-3.5 text-cyan-400" />
            <span>Predictive Intelligence Shell</span>
          </div>
          <p className="text-xs text-[var(--color-muted-foreground)] leading-relaxed">
            Forecast visualization will become available when WU-14 integrates the forecasting engine. Interactive multi-horizon fan charts and prediction intervals activate in WU-14.
          </p>
        </div>

        {/* Bottom Horizon Timeline Marks */}
        <div className="relative z-10 flex items-center justify-between text-[10px] font-mono text-[var(--color-muted-foreground)] border-t border-[var(--border-subtle)]/40 pt-2">
          <span>Observed Baseline</span>
          <span>Day +7</span>
          <span>Day +14</span>
          <span>Day +30</span>
        </div>
      </div>

      {/* Footer Info Strip */}
      <div className="flex items-center justify-between text-xs text-[var(--color-muted-foreground)] px-1">
        <div className="flex items-center gap-2">
          <ShieldCheck className="w-4 h-4 text-emerald-400" />
          <span>Strict boundary: Forecast computation and calibration bands integrate in WU-14.</span>
        </div>
        <span className="text-xs text-[var(--color-muted-foreground)] font-mono">
          WU-14 Forecasting Engine
        </span>
      </div>
    </GlassPanel>
  );
};

export default PredictiveForecastShell;
