import { describe, it, expect } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { GlassPanel } from './GlassPanel';
import { MetricCard } from './MetricCard';
import { Activity } from 'lucide-react';

describe('Deep-Space Glass Primitives & Metric Card Components', () => {
  describe('GlassPanel', () => {
    it('renders default glass panel with default styles', () => {
      const html = renderToString(
        React.createElement(GlassPanel, { className: 'custom-class' }, 'Content')
      );
      expect(html).toContain('Content');
      expect(html).toContain('bg-[var(--glass-bg)]');
      expect(html).toContain('border-[var(--glass-border)]');
      expect(html).toContain('backdrop-blur-xl');
      expect(html).toContain('custom-class');
    });

    it('renders elevated glass panel variant', () => {
      const html = renderToString(
        React.createElement(GlassPanel, { variant: 'elevated' }, 'Elevated')
      );
      expect(html).toContain('Elevated');
      expect(html).toContain('backdrop-blur-2xl');
      expect(html).toContain('shadow-2xl');
    });

    it('renders glowing variants correctly', () => {
      const cyanHtml = renderToString(
        React.createElement(GlassPanel, { variant: 'glow-cyan' }, 'Cyan')
      );
      expect(cyanHtml).toContain('shadow-glow-cyan');

      const violetHtml = renderToString(
        React.createElement(GlassPanel, { variant: 'glow-violet' }, 'Violet')
      );
      expect(violetHtml).toContain('shadow-glow-violet');

      const indigoHtml = renderToString(
        React.createElement(GlassPanel, { variant: 'glow-indigo' }, 'Indigo')
      );
      expect(indigoHtml).toContain('shadow-glow-indigo');
    });

    it('supports custom semantic HTML tag via `as` prop', () => {
      const html = renderToString(
        React.createElement(GlassPanel, { as: 'section' }, 'Section Content')
      );
      expect(html).toContain('<section');
      expect(html).toContain('Section Content');
    });
  });

  describe('MetricCard', () => {
    it('renders title, value, and subtitle', () => {
      const html = renderToString(
        React.createElement(MetricCard, {
          title: 'Total Savings',
          value: '$1,420.50',
          subtitle: 'Past 30 days',
        })
      );
      expect(html).toContain('Total Savings');
      expect(html).toContain('$1,420.50');
      expect(html).toContain('Past 30 days');
    });

    it('renders positive delta with trending up icon', () => {
      const html = renderToString(
        React.createElement(MetricCard, {
          title: 'Accuracy',
          value: '94.2%',
          delta: { value: '+4.5%', isPositive: true, trend: 'up' },
        })
      );
      expect(html).toContain('+4.5%');
      expect(html).toContain('text-emerald-400');
      expect(html).toContain('lucide-trending-up');
    });

    it('renders negative delta with trending down icon', () => {
      const html = renderToString(
        React.createElement(MetricCard, {
          title: 'Price Drop',
          value: '$49.99',
          delta: { value: '-12%', isPositive: false, trend: 'down' },
        })
      );
      expect(html).toContain('-12%');
      expect(html).toContain('text-rose-400');
      expect(html).toContain('lucide-trending-down');
    });

    it('renders badge and icon when provided', () => {
      const html = renderToString(
        React.createElement(MetricCard, {
          title: 'Live Engine',
          value: 'Online',
          badge: 'v1.4 Calibrated',
          icon: Activity,
          glow: 'cyan',
        })
      );
      expect(html).toContain('v1.4 Calibrated');
      expect(html).toContain('lucide-activity');
      expect(html).toContain('shadow-glow-cyan');
    });
  });
});
