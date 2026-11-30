import type { PredictiveIntelligenceResponse } from '../types';

/**
 * WU-14 Mock & Demonstration Fixtures (ADR-04, ADR-05, ADR-08, ADR-13, ADR-17)
 * All simulated demonstration data MUST be accompanied by the amber watermark:
 * "Simulated Demonstration Data — Non-Production"
 */

export const SIMULATED_DATA_WATERMARK = 'Simulated Demonstration Data — Non-Production';

// Fixture 1: Full N >= 5 with Calibrated 80%/95% Uncertainty Fan Bands
export const mockPredictiveCalibrated: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-calibrated',
  isSimulated: true,
  observationCount: 28,
  isDiscontinuous: false,
  isStaleBaseline: false,
  calibrationStatus: 'CALIBRATED',
  status: 'SUCCESS',
  historicalPoints: [
    { date: '2026-10-20', price: 379.99, provenance: 'Synthetic Channel Alpha' },
    { date: '2026-10-25', price: 369.99, provenance: 'Synthetic Channel Beta' },
    { date: '2026-11-01', price: 359.99, provenance: 'Synthetic Channel Alpha' },
    { date: '2026-11-08', price: 364.50, provenance: 'Synthetic Channel Gamma' },
    { date: '2026-11-15', price: 349.99, provenance: 'Synthetic Channel Delta' },
    { date: '2026-11-22', price: 339.99, provenance: 'Synthetic Channel Alpha' },
    { date: '2026-11-30', price: 329.00, provenance: 'Synthetic Channel Beta' },
  ],
  forecastPoints: [
    {
      date: '2026-11-30',
      price: 329.00,
      isForecast: false,
      lowerBound80: 329.00,
      upperBound80: 329.00,
      lowerBound95: 329.00,
      upperBound95: 329.00,
    },
    {
      date: '2026-12-07',
      price: 319.50,
      isForecast: true,
      lowerBound80: 309.00,
      upperBound80: 330.00,
      lowerBound95: 299.00,
      upperBound95: 340.00,
    },
    {
      date: '2026-12-14',
      price: 309.99,
      isForecast: true,
      lowerBound80: 295.00,
      upperBound80: 325.00,
      lowerBound95: 282.00,
      upperBound95: 338.00,
    },
    {
      date: '2026-12-21',
      price: 299.99,
      isForecast: true,
      lowerBound80: 280.00,
      upperBound80: 320.00,
      lowerBound95: 265.00,
      upperBound95: 335.00,
    },
    {
      date: '2026-12-30',
      price: 294.50,
      isForecast: true,
      lowerBound80: 270.00,
      upperBound80: 319.00,
      lowerBound95: 250.00,
      upperBound95: 339.00,
    },
  ],
  simulationScenarios: {
    buyNowPrice: 329.00,
    expectedSavingsByDay: {
      0: 0,
      7: 9.50,
      14: 19.01,
      21: 29.01,
      30: 34.50,
    },
    upwardPriceExposureByDay: {
      0: 0,
      7: 1.00,
      14: 9.00,
      21: 15.00,
      30: 24.50,
    },
    dropProbability: 0.78,
  },
  timingDecision: {
    signal: 'WAIT',
    confidenceScore: 88,
    urgency: 'MEDIUM',
    recommendedActionDate: '2026-12-14',
    reasoning: 'Upcoming seasonal promotion window detected. Historical patterns indicate high probability of discount within 14 days.',
  },
};

// Fixture 2: N >= 5 but Uncalibrated Bounds (requires warning badge)
export const mockPredictiveUncalibrated: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-uncalibrated',
  isSimulated: true,
  observationCount: 8,
  isDiscontinuous: false,
  isStaleBaseline: false,
  calibrationStatus: 'UNCALIBRATED',
  status: 'SUCCESS',
  historicalPoints: [
    { date: '2026-11-10', price: 199.99, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-15', price: 195.00, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-20', price: 189.99, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-25', price: 184.99, provenance: 'Synthetic Verified Provider' },
    { date: '2026-11-30', price: 179.99, provenance: 'Synthetic Verified Provider' },
  ],
  forecastPoints: [
    { date: '2026-11-30', price: 179.99, isForecast: false, lowerBound80: 179.99, upperBound80: 179.99 },
    { date: '2026-12-07', price: 175.00, isForecast: true, lowerBound80: 160.00, upperBound80: 190.00 },
    { date: '2026-12-14', price: 172.00, isForecast: true, lowerBound80: 155.00, upperBound80: 189.00 },
    { date: '2026-12-30', price: 169.00, isForecast: true, lowerBound80: 145.00, upperBound80: 193.00 },
  ],
  simulationScenarios: {
    buyNowPrice: 179.99,
    expectedSavingsByDay: {
      0: 0,
      7: 4.99,
      14: 7.99,
      30: 10.99,
    },
    upwardPriceExposureByDay: {
      0: 0,
      7: 10.01,
      14: 9.01,
      30: 13.01,
    },
    dropProbability: 0.62,
  },
  timingDecision: {
    signal: 'MONITOR',
    confidenceScore: 64,
    urgency: 'LOW',
    reasoning: 'Moderate probability of gradual drift downward, but uncertainty intervals remain uncalibrated.',
  },
};

// Fixture 3: 3 <= N < 5 Point-Only Estimate (Continuous curve SUPPRESSED)
export const mockPredictivePointOnly: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-point-only',
  isSimulated: true,
  observationCount: 4,
  isDiscontinuous: false,
  isStaleBaseline: false,
  calibrationStatus: 'PROVISIONAL_PARAMETRIC',
  status: 'SUCCESS',
  historicalPoints: [
    { date: '2026-11-18', price: 99.00, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-22', price: 95.00, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-26', price: 94.00, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-30', price: 89.99, provenance: 'Synthetic Verified Provider' },
  ],
  forecastPoints: [
    { date: '2026-12-30', price: 85.00, isForecast: true },
  ],
  simulationScenarios: {
    buyNowPrice: 89.99,
    expectedSavingsByDay: { 30: 4.99 },
    upwardPriceExposureByDay: { 30: 5.00 },
  },
  timingDecision: {
    signal: 'BUY_NOW',
    confidenceScore: 70,
    urgency: 'HIGH',
    reasoning: 'Product is currently near short-term low. Limited history available for continuous trajectory.',
  },
};

// Fixture 4: N < 3 Strict Mathematical Abstention
export const mockPredictiveInsufficient: PredictiveIntelligenceResponse = {
  productId: 'prod-demo-insufficient',
  isSimulated: true,
  observationCount: 2,
  calibrationStatus: 'INSUFFICIENT_CALIBRATION_DATA',
  status: 'INSUFFICIENT_DATA',
  message: 'Insufficient historical observations (< 3 observation days). Predictive forecasting requires at least 3 distinct observation days.',
  historicalPoints: [
    { date: '2026-11-28', price: 49.99, provenance: 'Synthetic Historical Record' },
    { date: '2026-11-30', price: 49.99, provenance: 'Synthetic Verified Provider' },
  ],
};

/**
 * Generate sensible demonstration predictive intelligence dataset.
 * Does NOT silently invent a $299.99 price when no valid baseline exists;
 * instead returns an explicitly labelled generic sample demonstration.
 */
export function getDemoPredictiveIntelligence(
  productId: string,
  baselinePrice?: number
): PredictiveIntelligenceResponse {
  const hasValidBaseline = typeof baselinePrice === 'number' && Number.isFinite(baselinePrice) && baselinePrice > 0;

  if (productId.includes('insufficient') || productId === 'prod-insufficient') {
    return {
      ...mockPredictiveInsufficient,
      productId,
      isSimulated: true,
    };
  }

  if (productId.includes('point-only') || productId === 'prod-point-only') {
    const p0 = hasValidBaseline ? baselinePrice : 100.00;
    return {
      ...mockPredictivePointOnly,
      productId,
      isSimulated: true,
      message: hasValidBaseline
        ? undefined
        : 'Generic Demonstration Estimate — No verified product baseline provided. Displaying uncalibrated sample demonstration data.',
      historicalPoints: [
        { date: '2026-11-18', price: Number((p0 * 1.08).toFixed(2)), provenance: 'Synthetic Historical Record' },
        { date: '2026-11-22', price: Number((p0 * 1.04).toFixed(2)), provenance: 'Synthetic Historical Record' },
        { date: '2026-11-26', price: Number((p0 * 1.02).toFixed(2)), provenance: 'Synthetic Historical Record' },
        { date: '2026-11-30', price: Number(p0.toFixed(2)), provenance: 'Synthetic Verified Provider' },
      ],
      forecastPoints: [
        { date: '2026-12-30', price: Number((p0 * 0.94).toFixed(2)), isForecast: true },
      ],
      simulationScenarios: {
        buyNowPrice: p0,
        expectedSavingsByDay: { 30: Number((p0 * 0.06).toFixed(2)) },
        upwardPriceExposureByDay: { 30: Number((p0 * 0.05).toFixed(2)) },
      },
      timingDecision: {
        signal: 'BUY_NOW',
        confidenceScore: 70,
        urgency: 'HIGH',
        reasoning: hasValidBaseline
          ? 'Product is currently near short-term low. Limited history available for continuous trajectory.'
          : 'Generic synthetic demonstration estimate. No verified baseline was supplied for this item.',
      },
    };
  }

  // If no valid baseline is provided, return a clearly labelled generic demonstration fixture
  const p0 = hasValidBaseline ? baselinePrice : 100.00;
  const isGeneric = !hasValidBaseline;

  return {
    productId,
    isSimulated: true,
    observationCount: 30,
    isDiscontinuous: false,
    isStaleBaseline: false,
    calibrationStatus: 'CALIBRATED',
    status: 'SUCCESS',
    message: isGeneric
      ? 'Generic Demonstration Forecast — No verified baseline price supplied for this product. Displaying uncalibrated nominal demonstration curve.'
      : undefined,
    historicalPoints: [
      { date: '2026-10-25', price: Number((p0 * 1.15).toFixed(2)), provenance: 'Synthetic Historical Record' },
      { date: '2026-11-01', price: Number((p0 * 1.10).toFixed(2)), provenance: 'Synthetic Historical Record' },
      { date: '2026-11-08', price: Number((p0 * 1.08).toFixed(2)), provenance: 'Synthetic Verified Provider' },
      { date: '2026-11-15', price: Number((p0 * 1.05).toFixed(2)), provenance: 'Synthetic Verified Provider' },
      { date: '2026-11-22', price: Number((p0 * 1.02).toFixed(2)), provenance: 'Synthetic Verified Provider' },
      { date: '2026-11-30', price: Number(p0.toFixed(2)), provenance: 'Synthetic Verified Provider' },
    ],
    forecastPoints: [
      {
        date: '2026-11-30',
        price: Number(p0.toFixed(2)),
        isForecast: false,
        lowerBound80: Number(p0.toFixed(2)),
        upperBound80: Number(p0.toFixed(2)),
        lowerBound95: Number(p0.toFixed(2)),
        upperBound95: Number(p0.toFixed(2)),
      },
      {
        date: '2026-12-07',
        price: Number((p0 * 0.97).toFixed(2)),
        isForecast: true,
        lowerBound80: Number((p0 * 0.94).toFixed(2)),
        upperBound80: Number((p0 * 1.00).toFixed(2)),
        lowerBound95: Number((p0 * 0.91).toFixed(2)),
        upperBound95: Number((p0 * 1.03).toFixed(2)),
      },
      {
        date: '2026-12-14',
        price: Number((p0 * 0.94).toFixed(2)),
        isForecast: true,
        lowerBound80: Number((p0 * 0.90).toFixed(2)),
        upperBound80: Number((p0 * 0.98).toFixed(2)),
        lowerBound95: Number((p0 * 0.86).toFixed(2)),
        upperBound95: Number((p0 * 1.02).toFixed(2)),
      },
      {
        date: '2026-12-21',
        price: Number((p0 * 0.91).toFixed(2)),
        isForecast: true,
        lowerBound80: Number((p0 * 0.86).toFixed(2)),
        upperBound80: Number((p0 * 0.96).toFixed(2)),
        lowerBound95: Number((p0 * 0.82).toFixed(2)),
        upperBound95: Number((p0 * 1.01).toFixed(2)),
      },
      {
        date: '2026-12-30',
        price: Number((p0 * 0.89).toFixed(2)),
        isForecast: true,
        lowerBound80: Number((p0 * 0.83).toFixed(2)),
        upperBound80: Number((p0 * 0.95).toFixed(2)),
        lowerBound95: Number((p0 * 0.78).toFixed(2)),
        upperBound95: Number((p0 * 1.00).toFixed(2)),
      },
    ],
    simulationScenarios: {
      buyNowPrice: p0,
      expectedSavingsByDay: {
        0: 0,
        7: Number((p0 * 0.03).toFixed(2)),
        14: Number((p0 * 0.06).toFixed(2)),
        21: Number((p0 * 0.09).toFixed(2)),
        30: Number((p0 * 0.11).toFixed(2)),
      },
      upwardPriceExposureByDay: {
        0: 0,
        7: Number((p0 * 0.01).toFixed(2)),
        14: Number((p0 * 0.02).toFixed(2)),
        21: Number((p0 * 0.03).toFixed(2)),
        30: Number((p0 * 0.05).toFixed(2)),
      },
      dropProbability: 0.74,
    },
    timingDecision: {
      signal: 'WAIT',
      confidenceScore: isGeneric ? 50 : 82,
      urgency: 'MEDIUM',
      recommendedActionDate: '2026-12-14',
      reasoning: isGeneric
        ? 'Generic synthetic demonstration forecast — baseline product price was not supplied. Values are nominal sample estimates and do not imply actual product pricing.'
        : 'Pricing trend exhibits strong seasonal discount probability over the next 14 to 30 days.',
    },
  };
}
