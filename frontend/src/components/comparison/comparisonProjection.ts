import type { PredictiveIntelligenceResponse } from '../../types';
import { formatPrice, getDisplayPrice, type CurrencyCode } from '../../currency';

export interface ProjectedSavingsDisplay {
  available: boolean;
  label: string;
  detail: string;
  dropProbText: string | null;
  signal: string | null;
}

export function getProjected30dSavingsDisplay(
  predictive: PredictiveIntelligenceResponse | null | undefined,
  currency: CurrencyCode,
  loading = false
): ProjectedSavingsDisplay {
  if (loading) {
    return {
      available: false,
      label: 'Loading projection...',
      detail: 'Checking 30-day forecast',
      dropProbText: null,
      signal: null,
    };
  }
  if (!predictive) {
    return {
      available: false,
      label: 'Projection unavailable',
      detail: 'No forecast response available',
      dropProbText: null,
      signal: null,
    };
  }
  if (predictive.forecastEligibility === 'INSUFFICIENT_DATA') {
    return {
      available: false,
      label: 'Insufficient data',
      detail: `Needs ≥ 3 genuine days (N=${predictive.distinctGenuineDays})`,
      dropProbText: null,
      signal: null,
    };
  }
  if (predictive.forecastEligibility === 'PROVISIONAL_POINT_ONLY') {
    return {
      available: false,
      label: 'Projection unavailable',
      detail: 'Point estimate only — savings suppressed',
      dropProbText: null,
      signal: null,
    };
  }

  const h30 = predictive.horizons?.find((h) => h.horizonDays === 30);
  if (
    !h30 ||
    h30.expectedSavings === null ||
    h30.expectedSavings === undefined ||
    !Number.isFinite(h30.expectedSavings) ||
    h30.expectedSavingsStatus === 'SUPPRESSED'
  ) {
    return {
      available: false,
      label: 'Projection suppressed',
      detail: 'Uncalibrated or insufficient evaluation samples',
      dropProbText: null,
      signal: null,
    };
  }

  const displaySavings = getDisplayPrice(h30.expectedSavings, currency);
  const formattedSavings = formatPrice(displaySavings, currency);
  const dropProbText =
    h30.dropProbability !== null && h30.dropProbability !== undefined && Number.isFinite(h30.dropProbability)
      ? `${Math.round(h30.dropProbability * 100)}% drop prob`
      : 'Drop prob unavailable';

  return {
    available: true,
    label: `Projected +${formattedSavings}`,
    detail: '30d forecast savings (not realized)',
    dropProbText,
    signal: predictive.timingDecision?.signal ?? predictive.purchaseSignal ?? null,
  };
}
