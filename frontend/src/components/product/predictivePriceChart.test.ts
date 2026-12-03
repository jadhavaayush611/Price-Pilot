import { describe, it, expect } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { PredictivePriceChart } from './PredictivePriceChart';
import {
  mockPredictiveCalibrated,
  mockPredictiveUncalibrated,
  mockPredictivePointOnly,
  mockPredictiveInsufficient,
  SIMULATED_DATA_WATERMARK
} from '../../fixtures/predictiveFixtures';
import type { PredictiveIntelligenceResponse } from '../../types';

describe('PredictivePriceChart (WU-14)', () => {
  it('renders loading state when isLoading is true', () => {
    const html = renderToString(
      React.createElement(PredictivePriceChart, {
        productName: 'Sony WH-1000XM5',
        currency: 'USD',
        isLoading: true,
      })
    );
    expect(html).toContain('aria-label="Loading Predictive Intelligence"');
    expect(html).toContain('Computing predictive trajectory...');
  });

  it('renders error state when isError is true or data is missing', () => {
    const html = renderToString(
      React.createElement(PredictivePriceChart, {
        productName: 'Sony WH-1000XM5',
        currency: 'USD',
        isError: true,
      })
    );
    expect(html).toContain('Predictive Intelligence Unavailable');
    expect(html).toContain('Live server communication could not be established');
  });

  describe('Mathematical Observation Thresholds (ADR-04)', () => {
    it('enforces strict mathematical abstention when N < 3', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: mockPredictiveInsufficient,
        })
      );
      // Verify ADR-04 abstention copy and no trend curves
      expect(html).toContain('Insufficient Historical Observations');
      expect(html).toContain('ADR-04 Mathematical Gate');
      expect(html).toContain('Observed Days: 2');
      expect(html).toContain('Required: ≥ 3');
      expect(html).toContain('strictly refuses to synthesize misleading trajectory lines');
      // No SVG paths for trajectory or fan bands
      expect(html).not.toContain('Projected Trajectory');
      expect(html).not.toContain('Fan Bands');
    });

    it('renders labeled point-only badge and suppresses continuous curves when 3 <= N < 5', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 89.99,
          currency: 'USD',
          data: mockPredictivePointOnly,
        })
      );
      // Verify point-only badge per ADR-04
      expect(html).toContain('Point Estimate Only');
      expect(html).toContain('Projected 30d Baseline: $85 (Point Estimate Only — Insufficient history for trend curve)');
      expect(html).toContain('Trajectory curves and fan intervals are suppressed because 4 observation days do not meet the minimum requirement of 5 distinct days');
      // Verify no continuous multi-point SVG chart
      expect(html).not.toContain('2D Fan Chart (WU-14)');
      expect(html).not.toContain('80% / 95% Fan Bands');
    });

    it('renders full 2D fan chart with historical and forecast points when N >= 5', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 329.00,
          currency: 'USD',
          data: mockPredictiveCalibrated,
        })
      );
      expect(html).toContain('2D Fan Chart (WU-14)');
      expect(html).toContain('Observed History (N=28)');
      expect(html).toContain('Projected Trajectory');
      expect(html).toContain('80% / 95% Fan Bands');
      expect(html).toContain('Calibrated');
      expect(html).toContain('ADR-05');
      // SVG chart elements
      expect(html).toContain('<svg');
      expect(html).toContain('<path');
      expect(html).toContain('Today');
    });

    it('displays explicit uncalibrated warning badge when calibrationStatus is UNCALIBRATED', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 179.99,
          currency: 'USD',
          data: mockPredictiveUncalibrated,
        })
      );
      expect(html).toContain('Uncalibrated Bounds');
      expect(html).not.toContain('Calibrated &bull; ADR-05');
      // Nullable metrics must never be coerced to $0 or 0%
      expect(html).toContain('Expected Savings');
      expect(html).toContain('N/A');
      expect(html).not.toContain('Drop probability: 0%');
    });

    it('renders safely when CONTINUOUS_CURVE_ELIGIBLE has an empty trajectoryPoints array', () => {
      const emptyTrajectoryData: PredictiveIntelligenceResponse = {
        ...mockPredictiveCalibrated,
        horizons: mockPredictiveCalibrated.horizons.map((h) => ({
          ...h,
          trajectoryPoints: [],
        })),
      };
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 329.00,
          currency: 'USD',
          data: emptyTrajectoryData,
        })
      );
      expect(html).not.toContain('NaN');
      expect(html).toContain('2D Fan Chart (WU-14)');
      expect(html).toContain('Observed History (N=28)');
    });

    it('treats UNCALIBRATED_DIAGNOSTIC_FAILURE as uncalibrated bounds', () => {
      const diagnosticFailData: PredictiveIntelligenceResponse = {
        ...mockPredictiveCalibrated,
        horizons: mockPredictiveCalibrated.horizons.map((h) => ({
          ...h,
          intervalCoverageStatus: 'UNCALIBRATED_DIAGNOSTIC_FAILURE',
          overallCalibrationStatus: 'UNCALIBRATED_DIAGNOSTIC_FAILURE',
        })),
      };
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 329.00,
          currency: 'USD',
          data: diagnosticFailData,
        })
      );
      expect(html).toContain('Uncalibrated Bounds');
      expect(html).not.toContain('Calibrated &bull; ADR-05');
    });
  });

  describe('Scenario Simulation & Timing Decision (ADR-08, ADR-09)', () => {
    it('renders the interactive Buy Now vs. Wait scenario section', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 329.00,
          currency: 'USD',
          data: mockPredictiveCalibrated,
        })
      );
      expect(html).toContain('Buy Now vs. Wait Scenario Simulation (ADR-08)');
      expect(html).toContain('Hold Period:');
      expect(html).toContain('Expected Savings');
      expect(html).toContain('Upward Price Exposure');
      expect(html).toContain('Day +14');
    });

    it('renders the ADR-09 timing decision signal and urgency', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currentPrice: 329.00,
          currency: 'USD',
          data: mockPredictiveCalibrated,
        })
      );
      expect(html).toContain('WAIT');
      expect(html).toContain('Upcoming seasonal promotion window detected');
      expect(html).toContain('Drop Prob: 74%');
    });
  });

  describe('Explicit Provenance & Watermark Guard (ADR-13, ADR-17)', () => {
    it('renders watermark when isSimulated is true across full, point-only, and insufficient states', () => {
      // Full chart state
      const fullHtml = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: { ...mockPredictiveCalibrated, isSimulated: true },
        })
      );
      expect(fullHtml).toContain(SIMULATED_DATA_WATERMARK);

      // Point-only state
      const pointHtml = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: { ...mockPredictivePointOnly, isSimulated: true },
        })
      );
      expect(pointHtml).toContain(SIMULATED_DATA_WATERMARK);

      // Insufficient data state
      const insuffHtml = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: { ...mockPredictiveInsufficient, isSimulated: true },
        })
      );
      expect(insuffHtml).toContain(SIMULATED_DATA_WATERMARK);
    });

    it('does NOT render watermark when isSimulated is false or undefined (verified live response)', () => {
      const liveData: PredictiveIntelligenceResponse = {
        ...mockPredictiveCalibrated,
        productId: 'prod-verified-live-uuid',
        isSimulated: false,
      };

      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: liveData,
        })
      );
      expect(html).not.toContain(SIMULATED_DATA_WATERMARK);
    });
  });

  describe('Numerical Sanitation & Bound Validation (Requirement 5)', () => {
    it('omits invalid or non-finite fan bands without corrupting SVG paths with NaN or Infinity', () => {
      const corruptedData: PredictiveIntelligenceResponse = {
        ...mockPredictiveCalibrated,
        dailyResampledSeries: [
          {
            utcDate: '2026-11-30',
            priceUsd: 329.00,
            genuineObservation: true,
          },
        ],
        horizons: mockPredictiveCalibrated.horizons.map((h) => ({
          ...h,
          interval80: {
            nominalCoverage: 0.8,
            lowerBound: -Infinity,
            upperBound: 330.00,
          },
          interval95: {
            nominalCoverage: 0.95,
            lowerBound: 350.00, // inverted: lower > upper
            upperBound: 300.00,
          },
          trajectoryPoints: [
            {
              dayOffset: 7,
              utcDate: '2026-12-07',
              predictedPriceUsd: 319.50,
            },
          ],
        })),
      };

      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: corruptedData,
        })
      );

      // Verify no NaN or Infinity exists anywhere in rendered SVG coordinates or attributes
      expect(html).not.toContain('NaN');
      expect(html).not.toContain('Infinity');
      expect(html).not.toContain('-Infinity');

      // Trajectory and dots still render safely
      expect(html).toContain('Today');
      expect(html).toContain('Observed History');
    });

    it('renders valid finite bounds correctly when data is well-formed', () => {
      const validData: PredictiveIntelligenceResponse = {
        ...mockPredictiveCalibrated,
        horizons: mockPredictiveCalibrated.horizons.map((h) => ({
          ...h,
          overallCalibrationStatus: 'CALIBRATED',
        })),
      };

      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: validData,
        })
      );

      expect(html).toContain('80% / 95% Fan Bands');
      expect(html).not.toContain('NaN');
    });
  });

  describe('Screen Reader Accessibility', () => {
    it('renders accessible hidden table for screen readers', () => {
      const html = renderToString(
        React.createElement(PredictivePriceChart, {
          productName: 'Sony WH-1000XM5',
          currency: 'USD',
          data: mockPredictiveCalibrated,
        })
      );
      expect(html).toContain('<table class="sr-only"');
      expect(html).toContain('<caption>Predictive Price Trajectory and Historical Observations for Sony WH-1000XM5</caption>');
      expect(html).toContain('Historical Observation');
      expect(html).toContain('Projected Estimate');
      expect(html).toContain('80% Interval');
      expect(html).toContain('95% Interval');
    });
  });
});
