import type { AlternativeType } from '../../types';

/**
 * Presentation-only mapping from backend AlternativeType enum to user-friendly label.
 */
export function formatAlternativeType(type?: AlternativeType | string): string {
  if (!type) return 'Alternative';
  switch (type.toUpperCase()) {
    case 'CHEAPER':
      return 'Cheaper Alternative';
    case 'SIMILAR':
      return 'Similar Product';
    case 'BETTER_VALUE':
      return 'Better Value';
    case 'PERFORMANCE_UPGRADE':
      return 'Performance Upgrade';
    case 'PREMIUM':
      return 'Premium Alternative';
    case 'BUDGET_FALLBACK':
      return 'Budget Alternative';
    default:
      return type.replace(/_/g, ' ');
  }
}
