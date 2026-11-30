import { describe, it, expect } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { ConfidenceRing } from './ConfidenceRing';
import { PredictiveForecastShell } from '../product/PredictiveForecastShell';
import { RecommendationCard } from '../recommendation/RecommendationCard';
import type { ProductWithPrices, ProductScore } from '../../types';

describe('WU-13 UI Components: ConfidenceRing & PredictiveForecastShell', () => {
  describe('ConfidenceRing', () => {
    it('renders with normalized 0-100 percentage values', () => {
      const html = renderToString(
        React.createElement(ConfidenceRing, { value: 89, label: 'Confidence' })
      );
      expect(html).toContain('89');
      expect(html).toContain('%');
      expect(html).toContain('Confidence');
      expect(html).toContain('role="progressbar"');
      expect(html).toContain('aria-valuenow="89"');
    });

    it('renders a deterministic score of 1 as score 1, not 100', () => {
      const html = renderToString(
        React.createElement(ConfidenceRing, { value: 1, label: 'Score' })
      );
      expect(html).toContain('aria-valuenow="1"');
      expect(html).not.toContain('aria-valuenow="100"');
      expect(html).toContain('>1<');
      expect(html).not.toContain('>100<');
      expect(html).not.toContain('%');
      expect(html).toContain('title="Score: 1/100"');
    });

    it('normalizes fractional confidence values when explicitly specified as fraction', () => {
      const html = renderToString(
        React.createElement(ConfidenceRing, { value: 0.75, valueScale: 'fraction', label: 'Confidence' })
      );
      expect(html).toContain('75');
      expect(html).toContain('%');
      expect(html).toContain('aria-valuenow="75"');
      expect(html).toContain('#00F0FF');
    });

    it('renders glow variants with respective colors', () => {
      const indigoHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 92, glow: 'indigo' })
      );
      expect(indigoHtml).toContain('#6366F1');

      const emeraldHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 95, glow: 'emerald' })
      );
      expect(emeraldHtml).toContain('#10B981');
    });

    it('handles edge cases safely (0, >100, negative, NaN, Infinity, -Infinity)', () => {
      // 0
      const zeroHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 0 })
      );
      expect(zeroHtml).toContain('aria-valuenow="0"');
      expect(zeroHtml).toContain('>0<');

      // > 100 clamped to 100
      const overHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 120 })
      );
      expect(overHtml).toContain('aria-valuenow="100"');
      expect(overHtml).toContain('>100<');

      // negative clamped to 0
      const negHtml = renderToString(
        React.createElement(ConfidenceRing, { value: -10 })
      );
      expect(negHtml).toContain('aria-valuenow="0"');
      expect(negHtml).toContain('>0<');

      // NaN clamped to 0 without rendering NaN
      const nanHtml = renderToString(
        React.createElement(ConfidenceRing, { value: NaN })
      );
      expect(nanHtml).toContain('aria-valuenow="0"');
      expect(nanHtml).not.toContain('NaN');
      expect(nanHtml).toContain('>0<');

      // Infinity clamped safely to 100 without rendering Infinity
      const infHtml = renderToString(
        React.createElement(ConfidenceRing, { value: Infinity })
      );
      expect(infHtml).toContain('aria-valuenow="100"');
      expect(infHtml).not.toContain('Infinity');
      expect(infHtml).toContain('>100<');

      // -Infinity clamped safely to 0 without rendering -Infinity
      const negInfHtml = renderToString(
        React.createElement(ConfidenceRing, { value: -Infinity })
      );
      expect(negInfHtml).toContain('aria-valuenow="0"');
      expect(negInfHtml).not.toContain('-Infinity');
      expect(negInfHtml).toContain('>0<');
    });

    it('renders score ring without a percentage suffix and confidence ring with one', () => {
      const scoreHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 85, label: 'Score' })
      );
      expect(scoreHtml).toContain('85');
      expect(scoreHtml).not.toContain('%');
      expect(scoreHtml).toContain('title="Score: 85/100"');

      const confHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 85, label: 'Confidence' })
      );
      expect(confHtml).toContain('85');
      expect(confHtml).toContain('%');
      expect(confHtml).toContain('title="Confidence: 85%"');
    });

    it('distinguishes Score vs Confidence semantic labels', () => {
      const scoreHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 85, label: 'Score' })
      );
      expect(scoreHtml).toContain('aria-label="Score"');
      expect(scoreHtml).toContain('Score');
      expect(scoreHtml).not.toContain('aria-label="Confidence"');

      const confHtml = renderToString(
        React.createElement(ConfidenceRing, { value: 92, label: 'Confidence' })
      );
      expect(confHtml).toContain('aria-label="Confidence"');
      expect(confHtml).toContain('Confidence');
    });
  });

  describe('RecommendationCard confidence & score handling', () => {
    const mockProduct: ProductWithPrices = {
      id: 'prod-rec-1',
      name: 'Sony WH-1000XM5',
      brand: 'Sony',
      description: 'Industry leading noise cancellation',
      category: 'Audio',
      imageUrl: 'https://example.com/sony.jpg',
      lowestPrice: 349.99,
      prices: [
        {
          id: 'price-1',
          currentPrice: 349.99,
          originalPrice: 399.99,
          discountPercentage: 12.5,
          productUrl: 'https://seller.com/item',
          lastUpdated: '2026-08-30T10:00:00Z',
        },
      ],
    };

    const mockScore: ProductScore = {
      productId: 'prod-rec-1',
      productName: 'Sony WH-1000XM5',
      overallScore: 88,
      baseScore: 88,
      personalizationContribution: 0,
      priceValueScore: 85,
      featureScore: 90,
      popularityScore: 92,
      breakdown: { price: 85, features: 90 },
      recommendationBadge: 'EXCELLENT',
    };

    it('handles missing score with missing confidence: shows neutral "Score unavailable", no fabricated 92 or 85, no ring', () => {
      const html = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            isRecommended: true,
            score: undefined,
            confidence: undefined,
          })
        )
      );
      expect(html).toContain('Score unavailable');
      expect(html).not.toContain('>92<');
      expect(html).not.toContain('>85<');
      expect(html).not.toContain('92/100');
      expect(html).not.toContain('85/100');
      expect(html).not.toContain('Score: 92');
      expect(html).not.toContain('Score: 85');
      expect(html).not.toContain('role="progressbar"');
      expect(html).not.toContain('Confidence:');
    });

    it('handles missing score with valid confidence: displays confidence independently, shows "Score unavailable", no fabricated 92 or 85', () => {
      const html = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            isRecommended: false,
            score: undefined,
            confidence: 0.94,
          })
        )
      );
      expect(html).toContain('Confidence:');
      expect(html).toContain('94%');
      expect(html).toContain('Score unavailable');
      expect(html).not.toContain('>92<');
      expect(html).not.toContain('>85<');
      expect(html).not.toContain('92/100');
      expect(html).not.toContain('85/100');
      expect(html).not.toContain('Score: 92');
      expect(html).not.toContain('Score: 85');
      expect(html).toContain('role="progressbar"');
      expect(html).toContain('aria-label="Confidence"');
      expect(html).not.toContain('aria-label="Score"');
    });

    it('handles NaN and Infinity scores: treats as absent, does not render NaN, Infinity, or fabricated 92/85', () => {
      const nanScore: ProductScore = { ...mockScore, overallScore: NaN };
      const nanHtml = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            isRecommended: true,
            score: nanScore,
            confidence: undefined,
          })
        )
      );
      expect(nanHtml).toContain('Score unavailable');
      expect(nanHtml).not.toContain('NaN');
      expect(nanHtml).not.toContain('>92<');
      expect(nanHtml).not.toContain('>85<');
      expect(nanHtml).not.toContain('92/100');
      expect(nanHtml).not.toContain('85/100');
      expect(nanHtml).not.toContain('Score: 92');
      expect(nanHtml).not.toContain('Score: 85');
      expect(nanHtml).not.toContain('role="progressbar"');

      const infScore: ProductScore = { ...mockScore, overallScore: Infinity };
      const infHtml = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            isRecommended: false,
            score: infScore,
            confidence: 0.82,
          })
        )
      );
      expect(infHtml).toContain('Confidence:');
      expect(infHtml).toContain('82%');
      expect(infHtml).toContain('Score unavailable');
      expect(infHtml).not.toContain('Infinity');
      expect(infHtml).not.toContain('>92<');
      expect(infHtml).not.toContain('>85<');
      expect(infHtml).not.toContain('92/100');
      expect(infHtml).not.toContain('85/100');
      expect(infHtml).not.toContain('Score: 92');
      expect(infHtml).not.toContain('Score: 85');
    });

    it('displays deterministic Score when confidence is null (never displays 0% or Confidence)', () => {
      const html = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            confidence: null as unknown as undefined,
            score: mockScore,
          })
        )
      );
      expect(html).toContain('Score:');
      expect(html).toContain('88');
      expect(html).toContain('/100');
      expect(html).not.toContain('Confidence:');
      expect(html).not.toContain('0%');
    });

    it('displays deterministic Score when confidence is undefined', () => {
      const html = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            confidence: undefined,
            score: mockScore,
          })
        )
      );
      expect(html).toContain('Score:');
      expect(html).toContain('88');
      expect(html).toContain('/100');
      expect(html).not.toContain('Confidence:');
    });

    it('displays deterministic Score when confidence is NaN or Infinity (does not convert to 0%)', () => {
      const nanHtml = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            confidence: NaN,
            score: mockScore,
          })
        )
      );
      expect(nanHtml).toContain('Score:');
      expect(nanHtml).toContain('88');
      expect(nanHtml).not.toContain('Confidence:');
      expect(nanHtml).not.toContain('NaN');
      expect(nanHtml).not.toContain('0%');

      const infHtml = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            confidence: Infinity,
            score: mockScore,
          })
        )
      );
      expect(infHtml).toContain('Score:');
      expect(infHtml).toContain('88');
      expect(infHtml).not.toContain('Confidence:');
      expect(infHtml).not.toContain('Infinity');
    });

    it('displays Confidence separately from deterministic Score when confidence is a valid finite number', () => {
      const html = renderToString(
        React.createElement(
          MemoryRouter,
          null,
          React.createElement(RecommendationCard, {
            product: mockProduct,
            confidence: 0.94,
            score: mockScore,
          })
        )
      );
      expect(html).toContain('Confidence:');
      expect(html).toContain('94%');
      expect(html).toContain('Score:');
      expect(html).toContain('88');
      expect(html).toContain('/100');
      expect(html).toContain('aria-label="Confidence"');
    });
  });

  describe('PredictiveForecastShell', () => {
    it('renders the visual forecast shell with horizon tabs and informational disclaimer', () => {
      const html = renderToString(
        React.createElement(PredictiveForecastShell, {
          productName: 'Sony WH-1000XM5',
          currentPriceFormatted: '$349.99',
        })
      );

      expect(html).toContain('Predictive Intelligence &amp; Trajectory');
      expect(html).toContain('Sony WH-1000XM5');
      expect(html).toContain('Current listed price: $349.99');
      expect(html).toContain('WU-14 Shell');
      expect(html).toContain('7 Days');
      expect(html).toContain('14 Days');
      expect(html).toContain('30 Days');
      expect(html).toContain('Strict boundary: Forecast computation and calibration bands integrate in WU-14.');
      expect(html).toContain('Forecast visualization will become available when WU-14 integrates the forecasting engine');
      expect(html).toContain('WU-14 Forecasting Engine');
      expect(html).not.toContain('Read WU-14 Spec');
    });

    it('does not render illustrative trajectory paths, projection cones, or fake trend graphics', () => {
      const html = renderToString(
        React.createElement(PredictiveForecastShell, {
          productName: 'Sony WH-1000XM5',
        })
      );

      // Verify no trajectory path, projection cone polygon, gradient trajectory, or animated baseline circles
      expect(html).not.toContain('<polygon');
      expect(html).not.toContain('forecastGrad');
      expect(html).not.toContain('coneGrad');
      expect(html).not.toContain('animate-ping');
      expect(html).not.toContain('M 40,130');
    });

    it('renders "Price unavailable" when current price is omitted or missing', () => {
      const html = renderToString(
        React.createElement(PredictiveForecastShell, {
          productName: 'Sony WH-1000XM5',
        })
      );

      expect(html).toContain('Current listed price: Price unavailable');
      expect(html).not.toContain('Live Baseline');
      expect(html).not.toContain('$0');
    });
  });
});
