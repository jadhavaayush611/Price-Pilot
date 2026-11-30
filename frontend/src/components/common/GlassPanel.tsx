import React from 'react';

export type GlassPanelVariant =
  | 'default'
  | 'elevated'
  | 'subtle'
  | 'glow-cyan'
  | 'glow-violet'
  | 'glow-indigo';

export interface GlassPanelProps extends React.HTMLAttributes<HTMLElement> {
  variant?: GlassPanelVariant;
  children?: React.ReactNode;
  className?: string;
  as?: React.ElementType;
  hoverEffect?: boolean;
}

const variantStyles: Record<GlassPanelVariant, string> = {
  default: 'bg-[var(--glass-bg)] border-[var(--glass-border)] shadow-glass backdrop-blur-xl',
  elevated: 'bg-[var(--surface-accent)]/80 border-[var(--glass-border)] shadow-2xl backdrop-blur-2xl',
  subtle: 'bg-[var(--surface-primary)]/40 border-[var(--border-subtle)] backdrop-blur-md',
  'glow-cyan': 'bg-[var(--glass-bg)] border-cyan-500/30 shadow-glow-cyan backdrop-blur-xl',
  'glow-violet': 'bg-[var(--glass-bg)] border-purple-500/30 shadow-glow-violet backdrop-blur-xl',
  'glow-indigo': 'bg-[var(--glass-bg)] border-indigo-500/30 shadow-glow-indigo backdrop-blur-xl',
};

export const GlassPanel: React.FC<GlassPanelProps> = ({
  variant = 'default',
  children,
  className = '',
  as: Component = 'div',
  hoverEffect = false,
  ...rest
}) => {
  const baseClasses = 'relative rounded-2xl border transition-all duration-300';
  const variantClass = variantStyles[variant] || variantStyles.default;
  const hoverClass = hoverEffect
    ? 'hover:border-[var(--accent-primary)]/40 hover:shadow-lg hover:-translate-y-0.5'
    : '';

  return (
    <Component
      className={`${baseClasses} ${variantClass} ${hoverClass} ${className}`}
      {...rest}
    >
      {children}
    </Component>
  );
};

export default GlassPanel;
