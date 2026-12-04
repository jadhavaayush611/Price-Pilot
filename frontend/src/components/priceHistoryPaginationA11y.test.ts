import { describe, it, expect } from 'vitest';
import priceHistorySrc from './PriceHistorySection.tsx?raw';

function hexToRgb(hex: string): { r: number; g: number; b: number } {
  const clean = hex.replace('#', '');
  return {
    r: parseInt(clean.slice(0, 2), 16),
    g: parseInt(clean.slice(2, 4), 16),
    b: parseInt(clean.slice(4, 6), 16),
  };
}

function relativeLuminance({ r, g, b }: { r: number; g: number; b: number }): number {
  const [rs, gs, bs] = [r, g, b].map((c) => {
    const s = c / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * rs + 0.7152 * gs + 0.0722 * bs;
}

function contrastRatio(hex1: string, hex2: string): number {
  const l1 = relativeLuminance(hexToRgb(hex1));
  const l2 = relativeLuminance(hexToRgb(hex2));
  return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
}

describe('Gate 2 Accessibility Remediation Regression', () => {
  it('PriceHistorySection pagination icon buttons define explicit accessible names and type="button"', () => {
    expect(priceHistorySrc).toContain('aria-label="Previous price history page"');
    expect(priceHistorySrc).toContain('aria-label="Next price history page"');
    expect(priceHistorySrc).toContain('type="button"');
  });

  it('remediated accent tokens (#4F46E5 dark primary, #0369A1 light cyan) meet WCAG AA 4.5:1 normal-text contrast', () => {
    // Before: #6366F1 vs #FFFFFF = 4.47:1; #0284C7 vs #FDFDFE = 4.03:1
    expect(contrastRatio('#FFFFFF', '#6366F1')).toBeLessThan(4.5);
    expect(contrastRatio('#0284C7', '#FDFDFE')).toBeLessThan(4.5);

    // After: #4F46E5 vs #FFFFFF >= 4.5:1; #0369A1 vs #FDFDFE >= 4.5:1
    expect(contrastRatio('#FFFFFF', '#4F46E5')).toBeGreaterThanOrEqual(4.5);
    expect(contrastRatio('#0369A1', '#FDFDFE')).toBeGreaterThanOrEqual(4.5);
  });
});
