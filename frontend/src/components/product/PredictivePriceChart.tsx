import React, { useState, useId } from 'react';
import { GlassPanel } from '../common/GlassPanel';
import {
  Sparkles,
  TrendingDown,
  TrendingUp,
  AlertTriangle,
  Clock,
  ShieldAlert,
  Info,
  Layers,
  ArrowRight
} from 'lucide-react';
import type {
  PredictiveIntelligenceResponse,
  CurrencyCode
} from '../../types';
import { formatPrice, getDisplayPrice } from '../../currency';
import { SIMULATED_DATA_WATERMARK } from '../../fixtures/predictiveFixtures';

export interface PredictivePriceChartProps {
  productId?: string;
  productName: string;
  currentPrice?: number;
  currency: CurrencyCode;
  data?: PredictiveIntelligenceResponse;
  isLoading?: boolean;
  isError?: boolean;
  className?: string;
}

export const PredictivePriceChart: React.FC<PredictivePriceChartProps> = ({
  productName,
  currentPrice,
  currency,
  data,
  isLoading = false,
  isError = false,
  className = '',
}) => {
  const chartId = useId();
  const [selectedHorizon, setSelectedHorizon] = useState<'7d' | '14d' | '30d'>('14d');
  const [activeSimulationDay, setActiveSimulationDay] = useState<number>(14);
  const [hoveredPointIndex, setHoveredPointIndex] = useState<number | null>(null);

  // 1. Loading State
  if (isLoading) {
    return (
      <GlassPanel
        variant="default"
        className={`p-6 border border-cyan-500/20 shadow-glow-cyan/20 ${className}`}
        aria-label="Loading Predictive Intelligence"
      >
        <div className="flex items-center gap-3 border-b border-[var(--border-subtle)] pb-4 animate-pulse">
          <div className="w-10 h-10 rounded-xl bg-cyan-500/10 border border-cyan-500/30" />
          <div className="space-y-2">
            <div className="h-4 w-48 bg-[var(--surface-muted)] rounded" />
            <div className="h-3 w-32 bg-[var(--surface-muted)] rounded" />
          </div>
        </div>
        <div className="h-64 mt-4 rounded-xl bg-[var(--surface-muted)]/50 animate-pulse flex items-center justify-center">
          <span className="text-xs text-[var(--color-muted-foreground)]">Computing predictive trajectory...</span>
        </div>
      </GlassPanel>
    );
  }

  // 2. Error State
  if (isError || !data) {
    return (
      <GlassPanel
        variant="default"
        className={`p-6 border border-rose-500/20 text-center ${className}`}
        aria-label="Predictive Forecasting Unavailable"
      >
        <div className="flex flex-col items-center justify-center py-8 gap-3">
          <div className="p-3 rounded-full bg-rose-500/10 border border-rose-500/30 text-rose-400">
            <ShieldAlert className="w-6 h-6" />
          </div>
          <h4 className="text-sm font-bold text-[var(--color-foreground)]">Predictive Intelligence Unavailable</h4>
          <p className="text-xs text-[var(--color-muted-foreground)] max-w-md">
            Unable to fetch pricing trajectory for {productName}. Live server communication could not be established.
          </p>
        </div>
      </GlassPanel>
    );
  }

  const observationCount = data.distinctGenuineDays ?? (data.historicalObservations?.length || 0);
  const isInsufficientData = data.forecastEligibility === 'INSUFFICIENT_DATA' || observationCount < 3;
  const isPointOnlyEstimate =
    !isInsufficientData &&
    (data.forecastEligibility === 'PROVISIONAL_POINT_ONLY' || (observationCount >= 3 && observationCount < 5));
  const horizonDays = selectedHorizon === '7d' ? 7 : selectedHorizon === '14d' ? 14 : 30;
  const activeHorizon = data.horizons?.find((h) => h.horizonDays === horizonDays) ?? data.horizons?.[0];
  const isUncalibrated = activeHorizon
    ? activeHorizon.intervalCoverageStatus !== 'CALIBRATED'
    : true;
  const isSimulated = Boolean(data.isSimulated);

  // 3. Insufficient Observations State (ADR-04: N < 3 strict mathematical abstention)
  if (isInsufficientData) {
    return (
      <GlassPanel
        variant="default"
        className={`p-6 border border-amber-500/30 shadow-sm ${className}`}
        aria-label="Insufficient Price Observations"
      >
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
          <div className="flex items-center gap-3">
            <div className="p-2.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-400 shrink-0">
              <AlertTriangle className="w-5 h-5" />
            </div>
            <div>
              <h3 className="text-base font-bold text-[var(--color-foreground)] tracking-tight">
                Predictive Price Trajectory
              </h3>
              <p className="text-xs text-[var(--color-muted-foreground)] mt-0.5">
                Mathematical Forecasting Engine (ADR-04 Abstention)
              </p>
            </div>
          </div>

          {isSimulated && (
            <span className="px-2.5 py-1 rounded-lg text-[10px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30 self-start sm:self-auto">
              {SIMULATED_DATA_WATERMARK}
            </span>
          )}
        </div>

        <div className="p-6 my-4 rounded-xl bg-amber-500/5 border border-amber-500/20 text-center space-y-2">
          <h4 className="text-sm font-semibold text-amber-300">Insufficient Historical Observations</h4>
          <p className="text-xs text-[var(--color-muted-foreground)] max-w-lg mx-auto leading-relaxed">
            {activeHorizon?.statusReason || 'Insufficient historical observations (< 3 distinct genuine UTC days). Predictive forecasting requires at least 3 distinct observation days.'}
          </p>
          <div className="inline-flex items-center gap-2 mt-2 px-3 py-1 rounded-full bg-[var(--surface-muted)] text-[11px] font-mono text-[var(--color-muted-foreground)] border border-[var(--border-subtle)]">
            <span>{`Observed Days: ${observationCount}`}</span>
            <span>&bull;</span>
            <span>Required: &ge; 3</span>
          </div>
        </div>

        <div className="flex items-center justify-between text-xs text-[var(--color-muted-foreground)] pt-2 border-t border-[var(--border-subtle)]">
          <span className="flex items-center gap-1.5">
            <Info className="w-3.5 h-3.5" />
            PricePilot strictly refuses to synthesize misleading trajectory lines with inadequate empirical history.
          </span>
          <span className="font-mono text-[10px]">ADR-04 Mathematical Gate</span>
        </div>
      </GlassPanel>
    );
  }

  // 4. Point-Only Estimate State (ADR-04: 3 <= N < 5)
  if (isPointOnlyEstimate) {
    const horizon30 = data.horizons?.find((h) => h.horizonDays === 30) ?? data.horizons?.[0];
    const pointPrice = horizon30?.pointForecast ?? null;
    const resolvedCurrent = currentPrice ?? horizon30?.currentOriginPrice ?? null;
    const currentPriceDisplay = resolvedCurrent !== null && Number.isFinite(resolvedCurrent)
      ? formatPrice(getDisplayPrice(resolvedCurrent, currency), currency)
      : 'Price unavailable';
    const pointPriceDisplay = pointPrice !== null && Number.isFinite(pointPrice)
      ? formatPrice(getDisplayPrice(pointPrice, currency), currency)
      : 'Estimate unavailable';

    return (
      <GlassPanel
        variant="default"
        className={`p-6 border border-cyan-500/20 shadow-glow-cyan/20 ${className}`}
        aria-label="Point Estimate Price Intelligence"
      >
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
          <div className="flex items-center gap-3">
            <div className="p-2.5 rounded-xl bg-cyan-500/10 border border-cyan-500/30 text-cyan-400 shrink-0">
              <Sparkles className="w-5 h-5" />
            </div>
            <div>
              <div className="flex items-center gap-2 flex-wrap">
                <h3 className="text-base font-bold text-[var(--color-foreground)] tracking-tight">
                  Predictive Price Trajectory
                </h3>
                <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">
                  Point Estimate Only
                </span>
              </div>
              <p className="text-xs text-[var(--color-muted-foreground)] mt-0.5">
                {`Preliminary baseline projection for ${productName}`}
              </p>
            </div>
          </div>

          {isSimulated && (
            <span className="px-2.5 py-1 rounded-lg text-[10px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30 self-start sm:self-auto">
              {SIMULATED_DATA_WATERMARK}
            </span>
          )}
        </div>

        {/* Labeled point-only badge per ADR-04 */}
        <div className="p-6 my-4 rounded-xl bg-gradient-to-r from-cyan-950/20 via-[var(--surface-muted)] to-indigo-950/20 border border-cyan-500/30 text-center space-y-3">
          <div className="inline-flex items-center gap-2 px-3.5 py-1.5 rounded-full bg-cyan-500/20 border border-cyan-500/40 text-cyan-300 text-xs font-bold font-mono shadow-xs">
            {`Projected 30d Baseline: ${pointPriceDisplay} (Point Estimate Only — Insufficient history for trend curve)`}
          </div>
          <p className="text-xs text-[var(--color-muted-foreground)] max-w-md mx-auto leading-relaxed">
            {`Trajectory curves and fan intervals are suppressed because ${observationCount} observation days do not meet the minimum requirement of 5 distinct days for continuous curves.`}
          </p>
          <div className="flex items-center justify-center gap-6 pt-2 text-xs font-mono">
            <div>
              <span className="text-[10px] text-[var(--color-muted-foreground)] block">Current Listed Price</span>
              <span className="font-bold text-[var(--color-foreground)]">{currentPriceDisplay}</span>
            </div>
            <ArrowRight className="w-4 h-4 text-cyan-400" />
            <div>
              <span className="text-[10px] text-[var(--color-muted-foreground)] block">Day +30 Projection</span>
              <span className="font-bold text-cyan-300">{pointPriceDisplay}</span>
            </div>
          </div>
        </div>

        {data.timingDecision && (
          <div className="p-4 rounded-xl bg-[var(--surface-muted)]/60 border border-[var(--border-subtle)] flex items-center justify-between text-xs">
            <div className="flex items-center gap-2">
              <span className="text-[10px] uppercase font-bold tracking-wider text-[var(--color-muted-foreground)]">Signal:</span>
              <span className="font-bold font-mono text-emerald-400">{data.timingDecision.signal}</span>
              <span className="text-[var(--color-muted-foreground)]">&bull;</span>
              <span className="text-[var(--color-muted-foreground)]">{data.timingDecision.reason}</span>
            </div>
            <span className="text-[10px] font-mono text-[var(--color-muted-foreground)]">ADR-09 Timing</span>
          </div>
        )}
      </GlassPanel>
    );
  }

  // 5. Full Trajectory Chart (N >= 5)
  const resampledSeries = data.dailyResampledSeries || [];
  const rawHistorical = resampledSeries.length > 0
    ? resampledSeries.map((p) => ({ date: p.utcDate, price: p.priceUsd }))
    : (data.historicalObservations || []).map((o) => ({ date: o.observedAt.slice(0, 10), price: o.canonicalPrice }));

  // Historical prices in active display currency (sanitized strictly for finite positive values)
  const historicalDisplay = rawHistorical
    .filter(p => typeof p.price === 'number' && Number.isFinite(p.price) && p.price > 0)
    .map(p => ({
      ...p,
      displayPrice: getDisplayPrice(p.price, currency),
    }));

  const trajectoryPoints = activeHorizon?.trajectoryPoints || [];
  const interval80 = activeHorizon?.calibrationTier !== 'TIER_3' ? activeHorizon?.interval80 : null;
  const interval95 = activeHorizon?.calibrationTier !== 'TIER_3' ? activeHorizon?.interval95 : null;

  // Forecast points from selected horizon trajectory
  const activeForecast = trajectoryPoints
    .filter(p => typeof p.predictedPriceUsd === 'number' && Number.isFinite(p.predictedPriceUsd) && p.predictedPriceUsd > 0)
    .map((p, idx, arr) => {
      const scale = arr.length > 0 ? (idx + 1) / arr.length : 1;
      const pointDisp = getDisplayPrice(p.predictedPriceUsd, currency);
      const l80 = interval80 && activeHorizon?.pointForecast
        ? getDisplayPrice(Math.max(0, p.predictedPriceUsd - (activeHorizon.pointForecast - interval80.lowerBound) * scale), currency)
        : null;
      const u80 = interval80 && activeHorizon?.pointForecast
        ? getDisplayPrice(p.predictedPriceUsd + (interval80.upperBound - activeHorizon.pointForecast) * scale, currency)
        : null;
      const l95 = interval95 && activeHorizon?.pointForecast
        ? getDisplayPrice(Math.max(0, p.predictedPriceUsd - (activeHorizon.pointForecast - interval95.lowerBound) * scale), currency)
        : null;
      const u95 = interval95 && activeHorizon?.pointForecast
        ? getDisplayPrice(p.predictedPriceUsd + (interval95.upperBound - activeHorizon.pointForecast) * scale, currency)
        : null;
      return {
        date: p.utcDate,
        price: p.predictedPriceUsd,
        isForecast: true,
        displayPrice: pointDisp,
        lower80: l80,
        upper80: u80,
        lower95: l95,
        upper95: u95,
      };
    });

  // Numerical sanitation: An interval is valid ONLY IF every point has finite lower & upper bounds, and lower <= upper
  const hasValid80Interval = activeForecast.length > 0 && activeForecast.every(
    p => p.lower80 !== null && p.upper80 !== null && Number.isFinite(p.lower80) && Number.isFinite(p.upper80) && p.lower80 <= p.upper80
  );
  const hasValid95Interval = activeForecast.length > 0 && activeForecast.every(
    p => p.lower95 !== null && p.upper95 !== null && Number.isFinite(p.lower95) && Number.isFinite(p.upper95) && p.lower95 <= p.upper95
  );
  const hasBounds = hasValid80Interval || hasValid95Interval;

  // Combine all valid finite points to compute min and max scale
  const allPrices: number[] = [
    ...historicalDisplay.map(p => p.displayPrice),
    ...activeForecast.map(p => p.displayPrice),
    ...(hasValid80Interval ? activeForecast.flatMap(p => [p.lower80!, p.upper80!]) : []),
    ...(hasValid95Interval ? activeForecast.flatMap(p => [p.lower95!, p.upper95!]) : []),
  ].filter((v): v is number => typeof v === 'number' && Number.isFinite(v) && v > 0);

  const minPrice = (allPrices.length > 0 ? Math.min(...allPrices) : 100) * 0.96;
  const maxPrice = (allPrices.length > 0 ? Math.max(...allPrices) : 200) * 1.04;
  const priceRange = Number.isFinite(maxPrice - minPrice) && (maxPrice - minPrice) > 0 ? (maxPrice - minPrice) : 1;

  // Chart dimensions
  const svgWidth = 640;
  const svgHeight = 220;
  const padLeft = 55;
  const padRight = 35;
  const padTop = 25;
  const padBottom = 35;
  const plotWidth = svgWidth - padLeft - padRight;
  const plotHeight = svgHeight - padTop - padBottom;

  const totalPoints = Math.max(historicalDisplay.length + activeForecast.length - 1, 1);

  // Map coordinate helpers with strict finite clamping
  const getX = (index: number) => padLeft + (index / totalPoints) * plotWidth;
  const getY = (price: number) => {
    if (!Number.isFinite(price) || priceRange <= 0) return padTop + plotHeight / 2;
    const clamped = Math.max(minPrice, Math.min(price, maxPrice));
    return padTop + plotHeight - ((clamped - minPrice) / priceRange) * plotHeight;
  };

  // Build SVG path for historical line
  const histPointsCoords = historicalDisplay.map((p, i) => ({
    x: getX(i),
    y: getY(p.displayPrice),
    ...p,
  }));
  const histPathD = histPointsCoords.reduce(
    (acc, pt, i) => `${acc} ${i === 0 ? 'M' : 'L'} ${pt.x},${pt.y}`,
    ''
  );

  // Build SVG path for forecast line
  const startIndex = Math.max(historicalDisplay.length - 1, 0);
  const forecastPointsCoords = activeForecast.map((p, i) => ({
    x: getX(startIndex + i),
    y: getY(p.displayPrice),
    ...p,
  }));
  const forecastPathD = forecastPointsCoords.reduce(
    (acc, pt, i) => `${acc} ${i === 0 ? 'M' : 'L'} ${pt.x},${pt.y}`,
    ''
  );

  // Uncertainty polygon paths (rendered only when validated finite intervals exist)
  let fan95PolygonD = '';
  let fan80PolygonD = '';

  if (hasValid95Interval) {
    const upper95Pts = forecastPointsCoords.map(pt => ({
      x: pt.x,
      y: getY(pt.upper95!),
    }));
    const lower95Pts = [...forecastPointsCoords].reverse().map(pt => ({
      x: pt.x,
      y: getY(pt.lower95!),
    }));
    fan95PolygonD = [...upper95Pts, ...lower95Pts].reduce(
      (acc, pt, i) => `${acc} ${i === 0 ? 'M' : 'L'} ${pt.x},${pt.y}`,
      ''
    ) + ' Z';
  }

  if (hasValid80Interval) {
    const upper80Pts = forecastPointsCoords.map(pt => ({
      x: pt.x,
      y: getY(pt.upper80!),
    }));
    const lower80Pts = [...forecastPointsCoords].reverse().map(pt => ({
      x: pt.x,
      y: getY(pt.lower80!),
    }));
    fan80PolygonD = [...upper80Pts, ...lower80Pts].reduce(
      (acc, pt, i) => `${acc} ${i === 0 ? 'M' : 'L'} ${pt.x},${pt.y}`,
      ''
    ) + ' Z';
  }

  // Active simulation metrics from selected horizon (ADR-08: preserve null without converting to 0)
  const hasSimulationPanel = Boolean(activeHorizon);
  const currentListed = currentPrice && Number.isFinite(currentPrice)
    ? getDisplayPrice(currentPrice, currency)
    : (activeHorizon?.currentOriginPrice ?? historicalDisplay[historicalDisplay.length - 1]?.displayPrice ?? 0);

  const expectedSavings: number | null =
    activeHorizon?.expectedSavings !== null && activeHorizon?.expectedSavings !== undefined && Number.isFinite(activeHorizon.expectedSavings)
      ? getDisplayPrice(activeHorizon.expectedSavings, currency)
      : null;

  const upwardRisk: number | null =
    activeHorizon?.potentialUpwardExposure !== null && activeHorizon?.potentialUpwardExposure !== undefined && Number.isFinite(activeHorizon.potentialUpwardExposure)
      ? getDisplayPrice(activeHorizon.potentialUpwardExposure, currency)
      : null;

  return (
    <GlassPanel
      variant="default"
      className={`p-6 flex flex-col gap-5 border border-cyan-500/20 shadow-glow-cyan/20 ${className}`}
      aria-label="Predictive Price Trajectory Chart"
      role="region"
    >
      {/* Header Bar */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
        <div className="flex items-center gap-3">
          <div className="p-2.5 rounded-xl bg-cyan-500/10 border border-cyan-500/30 text-cyan-400 shrink-0">
            <Sparkles className="w-5 h-5 animate-pulse" />
          </div>
          <div>
            <div className="flex items-center gap-2 flex-wrap">
              <h3 className="text-base font-bold text-[var(--color-foreground)] tracking-tight">
                Predictive Price Trajectory
              </h3>
              <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">
                2D Fan Chart (WU-14)
              </span>
              {isUncalibrated ? (
                <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30 flex items-center gap-1">
                  <AlertTriangle className="w-3 h-3" />
                  Uncalibrated Bounds — Exploratory Only
                </span>
              ) : (
                <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 flex items-center gap-1">
                  Calibrated &bull; ADR-05
                </span>
              )}
            </div>
            <p className="text-xs text-[var(--color-muted-foreground)] mt-0.5">
              {`Empirical historical observations & probabilistic forecast for ${productName}`}
            </p>
          </div>
        </div>

        {/* Right Controls: Watermark + Horizon Selector */}
        <div className="flex items-center gap-3 self-start sm:self-auto flex-wrap">
          {isSimulated && (
            <span className="px-2.5 py-1 rounded-lg text-[10px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">
              {SIMULATED_DATA_WATERMARK}
            </span>
          )}

          {/* Horizon Selector */}
          <div
            className="flex items-center p-1 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] gap-1"
            role="tablist"
            aria-label="Forecast horizon selection"
          >
            {(['7d', '14d', '30d'] as const).map((h) => {
              const isSelected = selectedHorizon === h;
              const label = h === '7d' ? '7 Days' : h === '14d' ? '14 Days' : '30 Days';
              return (
                <button
                  key={h}
                  type="button"
                  role="tab"
                  aria-selected={isSelected}
                  onClick={() => {
                    setSelectedHorizon(h);
                    setActiveSimulationDay(h === '7d' ? 7 : h === '14d' ? 14 : 30);
                  }}
                  className={`px-3 py-1 text-xs font-semibold rounded-lg transition-all cursor-pointer ${
                    isSelected
                      ? 'bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 shadow-xs'
                      : 'text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]'
                  }`}
                >
                  {label}
                </button>
              );
            })}
          </div>
        </div>
      </div>

      {/* Main Chart Area */}
      <div className="relative rounded-2xl bg-[var(--surface-muted)]/60 border border-[var(--border-subtle)] p-3 overflow-hidden">
        {/* Top Info Legend Strip */}
        <div className="flex items-center justify-between text-xs px-2 mb-2 flex-wrap gap-2">
          <div className="flex items-center gap-4 text-[11px] font-mono">
            <div className="flex items-center gap-1.5">
              <span className="w-2.5 h-2.5 rounded-full bg-cyan-400" />
              <span className="text-cyan-300">{`Observed History (N=${observationCount})`}</span>
            </div>
            <div className="flex items-center gap-1.5">
              <span className="w-3.5 h-0.5 border-t-2 border-dashed border-indigo-400" />
              <span className="text-indigo-300">Projected Trajectory</span>
            </div>
            {hasBounds && (
              <div className="flex items-center gap-1.5">
                <span className="w-2.5 h-2.5 rounded bg-indigo-500/30 border border-indigo-400/40" />
                <span className="text-purple-300">80% / 95% Fan Bands</span>
              </div>
            )}
          </div>

          <span className="text-[10px] font-mono text-[var(--color-muted-foreground)]">
            Horizon: Day +{horizonDays}
          </span>
        </div>

        {/* 2D SVG Chart Rendering */}
        <div className="relative w-full overflow-x-auto">
          <svg
            viewBox={`0 0 ${svgWidth} ${svgHeight}`}
            className="w-full h-auto min-w-[500px] select-none"
            aria-hidden="true"
          >
            <defs>
              {/* Uncertainty Cone Gradients */}
              <linearGradient id={`${chartId}-grad95`} x1="0" y1="0" x2="1" y2="0">
                <stop offset="0%" stopColor="#818cf8" stopOpacity="0.12" />
                <stop offset="100%" stopColor="#a855f7" stopOpacity="0.04" />
              </linearGradient>
              <linearGradient id={`${chartId}-grad80`} x1="0" y1="0" x2="1" y2="0">
                <stop offset="0%" stopColor="#818cf8" stopOpacity="0.25" />
                <stop offset="100%" stopColor="#a855f7" stopOpacity="0.10" />
              </linearGradient>
            </defs>

            {/* Horizontal Grid lines & Y-axis labels */}
            {[0, 0.25, 0.5, 0.75, 1].map((pct) => {
              const yVal = padTop + plotHeight * pct;
              const priceAtY = maxPrice - pct * priceRange;
              return (
                <g key={pct}>
                  <line
                    x1={padLeft}
                    y1={yVal}
                    x2={svgWidth - padRight}
                    y2={yVal}
                    stroke="rgba(255,255,255,0.07)"
                    strokeDasharray={pct === 1 || pct === 0 ? undefined : '3 3'}
                  />
                  <text
                    x={padLeft - 6}
                    y={yVal + 3}
                    textAnchor="end"
                    fill="var(--color-muted-foreground)"
                    fontSize="9"
                    fontFamily="monospace"
                  >
                    {formatPrice(priceAtY, currency)}
                  </text>
                </g>
              );
            })}

            {/* Vertical Boundary line separating History from Forecast */}
            <line
              x1={getX(startIndex)}
              y1={padTop}
              x2={getX(startIndex)}
              y2={padTop + plotHeight}
              stroke="rgba(6, 182, 212, 0.4)"
              strokeDasharray="2 2"
            />
            <text
              x={getX(startIndex)}
              y={padTop - 8}
              textAnchor="middle"
              fill="#06b6d4"
              fontSize="9"
              fontFamily="monospace"
              fontWeight="bold"
            >
              Today
            </text>

            {/* 95% Uncertainty Fan Band */}
            {fan95PolygonD && (
              <path
                d={fan95PolygonD}
                fill={`url(#${chartId}-grad95)`}
                stroke="rgba(168, 85, 247, 0.25)"
                strokeWidth="1"
              />
            )}

            {/* 80% Uncertainty Fan Band */}
            {fan80PolygonD && (
              <path
                d={fan80PolygonD}
                fill={`url(#${chartId}-grad80)`}
                stroke="rgba(129, 140, 248, 0.4)"
                strokeWidth="1"
              />
            )}

            {/* Historical Series (Solid Cyan Line) */}
            <path
              d={histPathD}
              fill="none"
              stroke="#06b6d4"
              strokeWidth="2.5"
              strokeLinecap="round"
              strokeLinejoin="round"
            />

            {/* Forecast Trajectory Series (Dashed Indigo/Violet Line) */}
            <path
              d={forecastPathD}
              fill="none"
              stroke="#818cf8"
              strokeWidth="2.5"
              strokeDasharray="5 4"
              strokeLinecap="round"
              strokeLinejoin="round"
            />

            {/* Historical Data Dots */}
            {histPointsCoords.map((pt, idx) => (
              <g
                key={`hist-${idx}`}
                className="cursor-pointer"
                onMouseEnter={() => setHoveredPointIndex(idx)}
                onMouseLeave={() => setHoveredPointIndex(null)}
              >
                <circle
                  cx={pt.x}
                  cy={pt.y}
                  r={hoveredPointIndex === idx ? 5 : 3.5}
                  fill="#06b6d4"
                  stroke="#08080E"
                  strokeWidth="2"
                />
              </g>
            ))}

            {/* Forecast Data Dots */}
            {forecastPointsCoords.map((pt, idx) => {
              const globalIdx = startIndex + idx;
              return (
                <g
                  key={`fc-${idx}`}
                  className="cursor-pointer"
                  onMouseEnter={() => setHoveredPointIndex(globalIdx)}
                  onMouseLeave={() => setHoveredPointIndex(null)}
                >
                  <circle
                    cx={pt.x}
                    cy={pt.y}
                    r={hoveredPointIndex === globalIdx ? 5 : 3.5}
                    fill="#818cf8"
                    stroke="#08080E"
                    strokeWidth="2"
                  />
                </g>
              );
            })}

            {/* X-axis Timeline labels */}
            <text
              x={getX(0)}
              y={svgHeight - 10}
              textAnchor="start"
              fill="var(--color-muted-foreground)"
              fontSize="9"
              fontFamily="monospace"
            >
              {historicalDisplay[0]?.date || 'History Start'}
            </text>
            <text
              x={getX(startIndex)}
              y={svgHeight - 10}
              textAnchor="middle"
              fill="var(--color-muted-foreground)"
              fontSize="9"
              fontFamily="monospace"
            >
              Observed
            </text>
            <text
              x={getX(totalPoints)}
              y={svgHeight - 10}
              textAnchor="end"
              fill="var(--color-muted-foreground)"
              fontSize="9"
              fontFamily="monospace"
            >
              {`+${horizonDays}d Horizon`}
            </text>
          </svg>
        </div>

        {/* Accessible hidden HTML table for screen readers */}
        <table className="sr-only">
          <caption>{`Predictive Price Trajectory and Historical Observations for ${productName}`}</caption>
          <thead>
            <tr>
              <th scope="col">Date</th>
              <th scope="col">Type</th>
              <th scope="col">Price</th>
              <th scope="col">80% Interval</th>
              <th scope="col">95% Interval</th>
            </tr>
          </thead>
          <tbody>
            {historicalDisplay.map((h, i) => (
              <tr key={`sr-hist-${i}`}>
                <td>{h.date}</td>
                <td>Historical Observation</td>
                <td>{formatPrice(h.displayPrice, currency)}</td>
                <td>N/A</td>
                <td>N/A</td>
              </tr>
            ))}
            {activeForecast.map((f, i) => (
              <tr key={`sr-fc-${i}`}>
                <td>{f.date}</td>
                <td>Projected Estimate</td>
                <td>{formatPrice(f.displayPrice, currency)}</td>
                <td>
                  {f.lower80 !== null && f.upper80 !== null
                    ? `${formatPrice(f.lower80, currency)} – ${formatPrice(f.upper80, currency)}`
                    : 'N/A'}
                </td>
                <td>
                  {f.lower95 !== null && f.upper95 !== null
                    ? `${formatPrice(f.lower95, currency)} – ${formatPrice(f.upper95, currency)}`
                    : 'N/A'}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {/* ADR-08: "Buy Now vs. Wait" Simulation Scenario Slider */}
      {hasSimulationPanel && (
        <div className="p-4 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)] space-y-3">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 border-b border-[var(--border-subtle)] pb-2">
            <div className="flex items-center gap-2">
              <Layers className="w-4 h-4 text-cyan-400" />
              <h4 className="text-xs font-bold text-[var(--color-foreground)] uppercase tracking-wider">
                Buy Now vs. Wait Scenario Simulation (ADR-08)
              </h4>
            </div>
            <span className="text-[10px] font-mono text-[var(--color-muted-foreground)]">
              Interactive Decision Support
            </span>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-3 gap-4 items-center">
            {/* Slider Control */}
            <div className="space-y-1.5 md:col-span-1">
              <label htmlFor={`${chartId}-scenario-slider`} className="text-xs text-[var(--color-muted-foreground)] flex justify-between">
                <span>Hold Period:</span>
                <span className="font-bold text-cyan-300 font-mono">{`Day +${activeSimulationDay}`}</span>
              </label>
              <input
                id={`${chartId}-scenario-slider`}
                type="range"
                min="0"
                max={horizonDays}
                step="7"
                value={activeSimulationDay}
                onChange={(e) => setActiveSimulationDay(Number(e.target.value))}
                className="w-full h-1.5 bg-[var(--surface-primary)] rounded-lg appearance-none cursor-pointer accent-cyan-400"
                aria-label="Simulation wait horizon in days"
              />
              <div className="flex justify-between text-[10px] font-mono text-[var(--color-muted-foreground)]">
                <span>Now (0d)</span>
                <span>+7d</span>
                <span>+14d</span>
                {horizonDays >= 30 && <span>+30d</span>}
              </div>
            </div>

            {/* Expected Savings vs Financial Exposure */}
            <div className="grid grid-cols-2 gap-2 md:col-span-2">
              <div className="p-2.5 rounded-lg bg-emerald-500/10 border border-emerald-500/20">
                <span className="text-[10px] uppercase font-bold text-emerald-400 flex items-center gap-1">
                  <TrendingDown className="w-3 h-3" />
                  Expected Savings
                </span>
                <span className="text-sm font-bold font-mono text-emerald-300 block mt-0.5">
                  {expectedSavings !== null
                    ? `+${formatPrice(expectedSavings, currency)}`
                    : `Suppressed (${activeHorizon?.expectedSavingsStatus ?? 'SUPPRESSED'})`}
                </span>
                <span className="text-[9px] text-[var(--color-muted-foreground)]">
                  {activeHorizon?.dropProbability !== null && activeHorizon?.dropProbability !== undefined
                    ? `Drop probability: ${Math.round(activeHorizon.dropProbability * 100)}% (${horizonDays}d)`
                    : `Drop probability: Unavailable (${activeHorizon?.probabilityCalibrationStatus ?? 'UNVALIDATED'})`}
                </span>
              </div>

              <div className="p-2.5 rounded-lg bg-rose-500/10 border border-rose-500/20">
                <span className="text-[10px] uppercase font-bold text-rose-400 flex items-center gap-1">
                  <TrendingUp className="w-3 h-3" />
                  Upward Price Exposure
                </span>
                <span className="text-sm font-bold font-mono text-rose-300 block mt-0.5">
                  {upwardRisk !== null
                    ? `-${formatPrice(upwardRisk, currency)}`
                    : `Unavailable (${activeHorizon?.upwardExposureStatus ?? 'SUPPRESSED'})`}
                </span>
                <span className="text-[9px] text-[var(--color-muted-foreground)]">
                  Risk if seasonal demand spikes
                </span>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* ADR-09 Purchase Timing Recommendation Strip */}
      {data.timingDecision && (
        <div className="p-3.5 rounded-xl bg-gradient-to-r from-cyan-950/20 via-[var(--surface-muted)] to-indigo-950/20 border border-cyan-500/30 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs">
          <div className="flex items-center gap-2.5 flex-wrap">
            <span className={`px-2.5 py-1 rounded-full text-xs font-mono font-bold uppercase tracking-wider border flex items-center gap-1.5 ${
              data.timingDecision.signal === 'BUY_NOW'
                ? 'bg-emerald-500/15 border-emerald-500/30 text-emerald-400'
                : data.timingDecision.signal === 'WAIT'
                ? 'bg-amber-500/15 border-amber-500/30 text-amber-300'
                : data.timingDecision.signal === 'MONITOR'
                ? 'bg-cyan-500/15 border-cyan-500/30 text-cyan-300'
                : 'bg-purple-500/15 border-purple-500/30 text-purple-300'
            }`}>
              {data.timingDecision.signal.replace(/_/g, ' ')}
            </span>
            <span className="text-[var(--color-foreground)] font-medium">
              {data.timingDecision.reason}
            </span>
          </div>

          <div className="flex items-center gap-3 text-[11px] font-mono text-[var(--color-muted-foreground)] shrink-0">
            <span className="px-2 py-0.5 rounded bg-[var(--surface-muted)] border border-[var(--border-subtle)]">
              {data.timingDecision.probabilityCalibrated && data.timingDecision.dropProbability !== null
                ? `Drop Prob: ${Math.round(data.timingDecision.dropProbability * 100)}%`
                : `Calib: ${data.timingDecision.probabilityCalibrationStatus ?? 'UNVALIDATED'}`}
            </span>
          </div>
        </div>
      )}

      {/* Footer Disclaimer */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between text-[11px] text-[var(--color-muted-foreground)] px-1 gap-2 border-t border-[var(--border-subtle)] pt-3">
        <div className="flex items-center gap-1.5">
          <Clock className="w-3.5 h-3.5 text-cyan-400 shrink-0" />
          <span>
            {`Current baseline: ${formatPrice(currentListed, currency)}. Forecast estimates are probabilistic distributions and not guaranteed prices.`}
          </span>
        </div>
        <span className="font-mono text-[10px] text-cyan-400 shrink-0">
          PricePilot Intelligence Engine &bull; WU-14
        </span>
      </div>
    </GlassPanel>
  );
};

export default PredictivePriceChart;
