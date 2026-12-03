import type { PredictiveIntelligenceResponse, HorizonForecast } from '../types';

/**
 * WU-14 Mock & Demonstration Fixtures (WU-10 / ADR-04, ADR-05, ADR-08, ADR-13, ADR-17)
 * All simulated demonstration data MUST be accompanied by the amber watermark:
 * "Simulated Demonstration Data — Non-Production"
 */
export const SIMULATED_DATA_WATERMARK = 'Simulated Demonstration Data — Non-Production';

function buildTrajectories(originPrice: number, endPrice: number, days: number, startDate = '2026-11-30') {
  const base = new Date(`${startDate}T00:00:00Z`).getTime();
  return Array.from({ length: days }, (_, idx) => {
    const step = idx + 1;
    const ratio = step / days;
    const predictedPriceUsd = Number((originPrice + (endPrice - originPrice) * ratio).toFixed(2));
    const utcDate = new Date(base + step * 86400000).toISOString().slice(0, 10);
    return { dayOffset: step, utcDate, predictedPriceUsd };
  });
}

function buildCalibratedHorizons(p0: number): HorizonForecast[] {
  const configs = [
    { days: 7, target: p0 * 0.97, prob: 0.62, savings: p0 * 0.03, exposure: p0 * 0.02 },
    { days: 14, target: p0 * 0.94, prob: 0.74, savings: p0 * 0.06, exposure: p0 * 0.04 },
    { days: 30, target: p0 * 0.89, prob: 0.78, savings: p0 * 0.11, exposure: p0 * 0.07 },
  ];
  return configs.map(({ days, target, prob, savings, exposure }) => {
    const point = Number(target.toFixed(2));
    return {
      horizonDays: days,
      forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
      selectedModel: 'HOLT',
      currentOriginPrice: Number(p0.toFixed(2)),
      pointForecast: point,
      trajectoryPoints: buildTrajectories(p0, point, days),
      interval80: {
        nominalCoverage: 0.8,
        lowerBound: Number((point * 0.96).toFixed(2)),
        upperBound: Number((point * 1.04).toFixed(2)),
      },
      interval95: {
        nominalCoverage: 0.95,
        lowerBound: Number((point * 0.92).toFixed(2)),
        upperBound: Number((point * 1.08).toFixed(2)),
      },
      calibrationTier: 'TIER_1',
      overallCalibrationStatus: 'CALIBRATED',
      intervalCoverageStatus: 'CALIBRATED',
      probabilityCalibrationStatus: 'CALIBRATED',
      calibrationSampleCount: 32,
      evaluationSampleCount: 32,
      dropProbability: prob,
      expectedSavings: Number(savings.toFixed(2)),
      expectedSavingsStatus: 'VALIDATED_EMPIRICAL',
      potentialUpwardExposure: Number(exposure.toFixed(2)),
      upwardExposureStatus: 'CALIBRATED',
      statusReason: 'Tier 1 ECDF simulation released (demo fixture)',
    };
  });
}

// Fixture 1: Full N >= 5 with Calibrated 80%/95% Uncertainty Fan Bands
export const mockPredictiveCalibrated: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-calibrated',
  productName: 'Studio Headphones Pro (Demo)',
  category: 'Electronics',
  currency: 'USD',
  isSimulated: true,
  forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
  genuineObservationCount: 28,
  distinctGenuineDays: 28,
  longestGapDays: 2,
  discontinuous: false,
  stale: false,
  latestGenuineObservedAt: '2026-11-30T12:00:00Z',
  historicalObservations: [
    { id: 'h-1', observedAt: '2026-10-20T12:00:00Z', rawPrice: 379.99, rawCurrency: 'USD', canonicalPrice: 379.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'h-2', observedAt: '2026-11-01T12:00:00Z', rawPrice: 359.99, rawCurrency: 'USD', canonicalPrice: 359.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'h-3', observedAt: '2026-11-15T12:00:00Z', rawPrice: 349.99, rawCurrency: 'USD', canonicalPrice: 349.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'h-4', observedAt: '2026-11-30T12:00:00Z', rawPrice: 329.00, rawCurrency: 'USD', canonicalPrice: 329.00, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
  ],
  dailyResampledSeries: [
    { utcDate: '2026-10-20', priceUsd: 379.99, genuineObservation: true, sourceObservedAt: '2026-10-20T12:00:00Z' },
    { utcDate: '2026-11-01', priceUsd: 359.99, genuineObservation: true, sourceObservedAt: '2026-11-01T12:00:00Z' },
    { utcDate: '2026-11-15', priceUsd: 349.99, genuineObservation: true, sourceObservedAt: '2026-11-15T12:00:00Z' },
    { utcDate: '2026-11-30', priceUsd: 329.00, genuineObservation: true, sourceObservedAt: '2026-11-30T12:00:00Z' },
  ],
  horizons: buildCalibratedHorizons(329.00),
  purchaseSignal: 'WAIT',
  timingDecision: {
    signal: 'WAIT',
    reason: 'Upcoming seasonal promotion window detected. Historical patterns indicate high probability of discount within 14 days.',
    evidence: ['Calibrated 14d dropProbability=0.74', 'Expected savings=$19.74'],
    dropProbability: 0.74,
    expectedSavings: 19.74,
    expectedSavingsStatus: 'VALIDATED_EMPIRICAL',
    potentialUpwardExposure: 13.16,
    probabilityCalibrationStatus: 'CALIBRATED',
    probabilityCalibrated: true,
    forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
    eligibleDistinctUtcDays: 28,
    verifiedInventoryUsed: false,
  },
  seasonality: { status: 'UNAVAILABLE', data: null },
  generatedAt: '2026-11-30T12:00:00Z',
};

// Fixture 2: N >= 5 but Uncalibrated Bounds (dropProbability strictly null)
export const mockPredictiveUncalibrated: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-uncalibrated',
  productName: 'Uncalibrated Demo Item',
  category: 'Electronics',
  currency: 'USD',
  isSimulated: true,
  forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
  genuineObservationCount: 8,
  distinctGenuineDays: 8,
  longestGapDays: 5,
  discontinuous: false,
  stale: false,
  latestGenuineObservedAt: '2026-11-30T12:00:00Z',
  historicalObservations: [
    { id: 'u-1', observedAt: '2026-11-10T12:00:00Z', rawPrice: 199.99, rawCurrency: 'USD', canonicalPrice: 199.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'u-2', observedAt: '2026-11-20T12:00:00Z', rawPrice: 189.99, rawCurrency: 'USD', canonicalPrice: 189.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'u-3', observedAt: '2026-11-30T12:00:00Z', rawPrice: 179.99, rawCurrency: 'USD', canonicalPrice: 179.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
  ],
  dailyResampledSeries: [
    { utcDate: '2026-11-10', priceUsd: 199.99, genuineObservation: true, sourceObservedAt: '2026-11-10T12:00:00Z' },
    { utcDate: '2026-11-20', priceUsd: 189.99, genuineObservation: true, sourceObservedAt: '2026-11-20T12:00:00Z' },
    { utcDate: '2026-11-30', priceUsd: 179.99, genuineObservation: true, sourceObservedAt: '2026-11-30T12:00:00Z' },
  ],
  horizons: [7, 14, 30].map((days) => ({
    horizonDays: days,
    forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
    selectedModel: 'NAIVE_DRIFT',
    currentOriginPrice: 179.99,
    pointForecast: 175.00,
    trajectoryPoints: buildTrajectories(179.99, 175.00, days),
    interval80: null,
    interval95: null,
    calibrationTier: 'TIER_2',
    overallCalibrationStatus: 'PROVISIONAL_PARAMETRIC',
    intervalCoverageStatus: 'UNCALIBRATED',
    probabilityCalibrationStatus: 'UNCALIBRATED_SAMPLE_SIZE',
    calibrationSampleCount: 12,
    evaluationSampleCount: 12,
    dropProbability: null,
    expectedSavings: null,
    expectedSavingsStatus: 'SUPPRESSED',
    potentialUpwardExposure: null,
    upwardExposureStatus: 'UNCALIBRATED',
    statusReason: 'Tier 2 sample size insufficient for dropProbability',
  })),
  purchaseSignal: 'MONITOR',
  timingDecision: {
    signal: 'MONITOR',
    reason: 'Moderate drift downward, but uncertainty intervals and drop probabilities remain uncalibrated.',
    evidence: ['Tier 2 sample size < 30'],
    dropProbability: null,
    expectedSavings: null,
    expectedSavingsStatus: 'SUPPRESSED',
    potentialUpwardExposure: null,
    probabilityCalibrationStatus: 'UNCALIBRATED_SAMPLE_SIZE',
    probabilityCalibrated: false,
    forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
    eligibleDistinctUtcDays: 8,
    verifiedInventoryUsed: false,
  },
  seasonality: { status: 'UNAVAILABLE', data: null },
  generatedAt: '2026-11-30T12:00:00Z',
};

// Fixture 3: 3 <= N < 5 Point-Only Estimate (Continuous curve SUPPRESSED, trajectoryPoints: [])
export const mockPredictivePointOnly: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-point-only',
  productName: 'Point-Only Demo Item',
  category: 'Electronics',
  currency: 'USD',
  isSimulated: true,
  forecastEligibility: 'PROVISIONAL_POINT_ONLY',
  genuineObservationCount: 4,
  distinctGenuineDays: 4,
  longestGapDays: 4,
  discontinuous: false,
  stale: false,
  latestGenuineObservedAt: '2026-11-30T12:00:00Z',
  historicalObservations: [
    { id: 'p-1', observedAt: '2026-11-18T12:00:00Z', rawPrice: 99.00, rawCurrency: 'USD', canonicalPrice: 99.00, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'p-2', observedAt: '2026-11-22T12:00:00Z', rawPrice: 95.00, rawCurrency: 'USD', canonicalPrice: 95.00, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'p-3', observedAt: '2026-11-26T12:00:00Z', rawPrice: 94.00, rawCurrency: 'USD', canonicalPrice: 94.00, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'p-4', observedAt: '2026-11-30T12:00:00Z', rawPrice: 89.99, rawCurrency: 'USD', canonicalPrice: 89.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
  ],
  dailyResampledSeries: [
    { utcDate: '2026-11-18', priceUsd: 99.00, genuineObservation: true, sourceObservedAt: '2026-11-18T12:00:00Z' },
    { utcDate: '2026-11-22', priceUsd: 95.00, genuineObservation: true, sourceObservedAt: '2026-11-22T12:00:00Z' },
    { utcDate: '2026-11-26', priceUsd: 94.00, genuineObservation: true, sourceObservedAt: '2026-11-26T12:00:00Z' },
    { utcDate: '2026-11-30', priceUsd: 89.99, genuineObservation: true, sourceObservedAt: '2026-11-30T12:00:00Z' },
  ],
  horizons: [7, 14, 30].map((days) => ({
    horizonDays: days,
    forecastEligibility: 'PROVISIONAL_POINT_ONLY',
    selectedModel: 'NAIVE_DRIFT',
    currentOriginPrice: 89.99,
    pointForecast: days === 30 ? 85.00 : null,
    trajectoryPoints: [],
    interval80: null,
    interval95: null,
    calibrationTier: 'TIER_3',
    overallCalibrationStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    intervalCoverageStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    probabilityCalibrationStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    calibrationSampleCount: 0,
    evaluationSampleCount: 0,
    dropProbability: null,
    expectedSavings: null,
    expectedSavingsStatus: 'SUPPRESSED',
    potentialUpwardExposure: null,
    upwardExposureStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    statusReason: 'Provisional point estimate only (3 <= N < 5)',
  })),
  purchaseSignal: 'BUY_NOW',
  timingDecision: {
    signal: 'BUY_NOW',
    reason: 'Product is currently near short-term low. Limited history available for continuous trajectory.',
    evidence: ['3 <= N < 5 provisional point estimate only'],
    dropProbability: null,
    expectedSavings: null,
    expectedSavingsStatus: 'SUPPRESSED',
    potentialUpwardExposure: null,
    probabilityCalibrationStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    probabilityCalibrated: false,
    forecastEligibility: 'PROVISIONAL_POINT_ONLY',
    eligibleDistinctUtcDays: 4,
    verifiedInventoryUsed: false,
  },
  seasonality: { status: 'UNAVAILABLE', data: null },
  generatedAt: '2026-11-30T12:00:00Z',
};

// Fixture 4: N < 3 Strict Mathematical Abstention
export const mockPredictiveInsufficient: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-insufficient',
  productName: 'Insufficient History Demo Item',
  category: 'Electronics',
  currency: 'USD',
  isSimulated: true,
  forecastEligibility: 'INSUFFICIENT_DATA',
  genuineObservationCount: 2,
  distinctGenuineDays: 2,
  longestGapDays: 2,
  discontinuous: false,
  stale: false,
  latestGenuineObservedAt: '2026-11-30T12:00:00Z',
  historicalObservations: [
    { id: 'i-1', observedAt: '2026-11-28T12:00:00Z', rawPrice: 49.99, rawCurrency: 'USD', canonicalPrice: 49.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
    { id: 'i-2', observedAt: '2026-11-30T12:00:00Z', rawPrice: 49.99, rawCurrency: 'USD', canonicalPrice: 49.99, canonicalCurrency: 'USD', provenanceType: 'SIMULATED', verificationStatus: 'VERIFIED' },
  ],
  dailyResampledSeries: [
    { utcDate: '2026-11-28', priceUsd: 49.99, genuineObservation: true, sourceObservedAt: '2026-11-28T12:00:00Z' },
    { utcDate: '2026-11-30', priceUsd: 49.99, genuineObservation: true, sourceObservedAt: '2026-11-30T12:00:00Z' },
  ],
  horizons: [7, 14, 30].map((days) => ({
    horizonDays: days,
    forecastEligibility: 'INSUFFICIENT_DATA',
    selectedModel: 'NAIVE_DRIFT',
    currentOriginPrice: null,
    pointForecast: null,
    trajectoryPoints: [],
    interval80: null,
    interval95: null,
    calibrationTier: 'TIER_3',
    overallCalibrationStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    intervalCoverageStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    probabilityCalibrationStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    calibrationSampleCount: 0,
    evaluationSampleCount: 0,
    dropProbability: null,
    expectedSavings: null,
    expectedSavingsStatus: 'SUPPRESSED',
    potentialUpwardExposure: null,
    upwardExposureStatus: 'INSUFFICIENT_CALIBRATION_DATA',
    statusReason: 'Insufficient genuine observation days (N < 3)',
  })),
  purchaseSignal: 'INSUFFICIENT_DATA',
  timingDecision: null,
  seasonality: { status: 'UNAVAILABLE', data: null },
  generatedAt: '2026-11-30T12:00:00Z',
};

export function getDemoPredictiveIntelligence(
  productId: string,
  baselinePrice?: number
): PredictiveIntelligenceResponse {
  const hasValidBaseline = typeof baselinePrice === 'number' && Number.isFinite(baselinePrice) && baselinePrice > 0;

  if (productId.includes('insufficient') || productId === 'prod-insufficient') {
    return { ...mockPredictiveInsufficient, productId, isSimulated: true };
  }
  if (productId.includes('point-only') || productId === 'prod-point-only') {
    return { ...mockPredictivePointOnly, productId, isSimulated: true };
  }

  const p0 = hasValidBaseline ? baselinePrice : 100.00;
  return {
    ...mockPredictiveCalibrated,
    productId,
    isSimulated: true,
    horizons: buildCalibratedHorizons(p0),
  };
}
