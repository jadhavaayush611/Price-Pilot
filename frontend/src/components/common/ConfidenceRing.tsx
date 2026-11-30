import React from 'react';

export interface ConfidenceRingProps {
  value: number;
  valueScale?: 'percentage' | 'fraction';
  label?: string;
  size?: number;
  strokeWidth?: number;
  glow?: 'cyan' | 'indigo' | 'violet' | 'emerald';
  showPercentage?: boolean;
  className?: string;
  title?: string;
}

const glowColors: Record<string, { stroke: string; glowClass: string }> = {
  cyan: {
    stroke: '#00F0FF',
    glowClass: 'drop-shadow-[0_0_8px_rgba(0,240,255,0.5)]',
  },
  indigo: {
    stroke: '#6366F1',
    glowClass: 'drop-shadow-[0_0_8px_rgba(99,102,241,0.5)]',
  },
  violet: {
    stroke: '#A855F7',
    glowClass: 'drop-shadow-[0_0_8px_rgba(168,85,247,0.5)]',
  },
  emerald: {
    stroke: '#10B981',
    glowClass: 'drop-shadow-[0_0_8px_rgba(16,185,129,0.5)]',
  },
};

export const ConfidenceRing: React.FC<ConfidenceRingProps> = ({
  value,
  valueScale = 'percentage',
  label,
  size = 48,
  strokeWidth = 4,
  glow = 'cyan',
  showPercentage,
  className = '',
  title,
}) => {
  // Normalize and clamp value safely
  let safeValue = 0;
  if (typeof value === 'number' && !Number.isNaN(value)) {
    if (value === Infinity) {
      safeValue = 100;
    } else if (value === -Infinity) {
      safeValue = 0;
    } else if (valueScale === 'fraction') {
      // Explicit fractional normalization (0.0 to 1.0)
      safeValue = value * 100;
    } else {
      // Percentage or direct 0-100 score scale (do not infer fractions; e.g. 1 renders as 1, not 100)
      safeValue = value;
    }
  }

  const normalizedValue = Math.max(0, Math.min(100, safeValue));
  const roundedValue = Math.round(normalizedValue);

  const radius = (size - strokeWidth) / 2;
  const circumference = 2 * Math.PI * radius;
  const strokeDashoffset = circumference - (normalizedValue / 100) * circumference;

  const colorConfig = glowColors[glow] || glowColors.cyan;
  const effectiveLabel = label || 'Confidence';

  // For a deterministic score, do not display a % suffix unless explicitly requested
  const shouldShowPercentage = showPercentage !== undefined ? showPercentage : (effectiveLabel !== 'Score');

  const defaultTitle = effectiveLabel === 'Score'
    ? `Score: ${roundedValue}/100`
    : `${effectiveLabel}: ${roundedValue}%`;

  return (
    <div
      className={`inline-flex flex-col items-center justify-center ${className}`}
      title={title || defaultTitle}
      role="progressbar"
      aria-valuenow={roundedValue}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-label={effectiveLabel}
    >
      <div className="relative" style={{ width: size, height: size }}>
        <svg
          width={size}
          height={size}
          viewBox={`0 0 ${size} ${size}`}
          className="transform -rotate-90"
        >
          {/* Background track circle */}
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="transparent"
            stroke="currentColor"
            strokeWidth={strokeWidth}
            className="text-[var(--border-subtle)]"
          />
          {/* Progress circle */}
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="transparent"
            stroke={colorConfig.stroke}
            strokeWidth={strokeWidth}
            strokeDasharray={circumference}
            strokeDashoffset={strokeDashoffset}
            strokeLinecap="round"
            className={`transition-all duration-700 ease-out ${colorConfig.glowClass}`}
          />
        </svg>

        {/* Center score label */}
        <div className="absolute inset-0 flex items-center justify-center font-mono font-bold text-[11px] text-[var(--color-foreground)] select-none">
          {roundedValue}
          {shouldShowPercentage && <span className="text-[8px] font-normal opacity-70">%</span>}
        </div>
      </div>

      {label && (
        <span className="text-[10px] font-medium text-[var(--color-muted-foreground)] uppercase tracking-wider mt-1 text-center truncate max-w-[72px]">
          {label}
        </span>
      )}
    </div>
  );
};

export default ConfidenceRing;
