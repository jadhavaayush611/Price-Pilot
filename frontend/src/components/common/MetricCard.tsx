import React from 'react';
import type { LucideIcon } from 'lucide-react';
import { TrendingUp, TrendingDown, Minus } from 'lucide-react';
import { GlassPanel } from './GlassPanel';
import type { GlassPanelVariant } from './GlassPanel';

export interface MetricDelta {
  value: string | number;
  isPositive?: boolean;
  trend?: 'up' | 'down' | 'neutral';
}

export interface MetricCardProps {
  title: string;
  value: string | number;
  subtitle?: string;
  delta?: MetricDelta;
  icon?: LucideIcon | React.ComponentType<{ className?: string }>;
  badge?: string;
  glow?: 'cyan' | 'violet' | 'indigo' | 'none';
  variant?: GlassPanelVariant;
  className?: string;
  onClick?: () => void;
  loading?: boolean;
}

const glowVariantMap: Record<string, GlassPanelVariant> = {
  cyan: 'glow-cyan',
  violet: 'glow-violet',
  indigo: 'glow-indigo',
  none: 'default',
};

export const MetricCard: React.FC<MetricCardProps> = ({
  title,
  value,
  subtitle,
  delta,
  icon: Icon,
  badge,
  glow = 'none',
  variant,
  className = '',
  onClick,
  loading = false,
}) => {
  const panelVariant = variant || (glow !== 'none' ? glowVariantMap[glow] : 'default');

  const trend = delta
    ? delta.trend ?? (delta.isPositive !== undefined ? (delta.isPositive ? 'up' : 'down') : 'neutral')
    : 'neutral';

  return (
    <GlassPanel
      variant={panelVariant}
      className={`p-5 flex flex-col justify-between ${onClick ? 'cursor-pointer' : ''} ${className}`}
      hoverEffect={Boolean(onClick)}
      onClick={onClick}
    >
      {/* Top Header: Title, Icon & Optional Badge */}
      <div className="flex items-start justify-between gap-3 mb-3">
        <div className="flex flex-col">
          <span className="text-xs font-medium text-[var(--color-muted-foreground)] tracking-wide uppercase">
            {title}
          </span>
          {badge && (
            <span className="mt-1 inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-semibold bg-[var(--surface-accent)] text-[var(--color-primary)] border border-[var(--color-border)]">
              {badge}
            </span>
          )}
        </div>
        {Icon && (
          <div className="p-2.5 rounded-xl bg-[var(--surface-accent)]/60 text-[var(--color-primary)] border border-[var(--color-border)] shrink-0">
            <Icon className="w-5 h-5" />
          </div>
        )}
      </div>

      {/* Main Metric Value & Delta */}
      <div className="flex flex-col gap-1">
        {loading ? (
          <div className="h-9 w-28 bg-[var(--surface-accent)]/50 rounded-lg animate-pulse my-1" />
        ) : (
          <div className="text-2xl sm:text-3xl font-bold tracking-tight text-[var(--color-foreground)]">
            {value}
          </div>
        )}

        {/* Footer / Delta & Subtitle */}
        <div className="flex items-center justify-between text-xs text-[var(--color-muted-foreground)] mt-1">
          {delta && (
            <div
              className={`inline-flex items-center gap-1 font-medium ${
                trend === 'up'
                  ? 'text-emerald-400'
                  : trend === 'down'
                  ? 'text-rose-400'
                  : 'text-[var(--color-muted-foreground)]'
              }`}
            >
              {trend === 'up' ? (
                <TrendingUp className="w-3.5 h-3.5" />
              ) : trend === 'down' ? (
                <TrendingDown className="w-3.5 h-3.5" />
              ) : (
                <Minus className="w-3.5 h-3.5" />
              )}
              <span>{delta.value}</span>
            </div>
          )}
          {subtitle && <span className="truncate">{subtitle}</span>}
        </div>
      </div>
    </GlassPanel>
  );
};

export default MetricCard;
