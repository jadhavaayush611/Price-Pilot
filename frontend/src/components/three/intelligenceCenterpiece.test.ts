import { describe, it, expect, vi, afterEach } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { Intelligence2DFallbackCenterpiece } from './Intelligence2DFallbackCenterpiece';
import { IntelligenceCanvas } from './IntelligenceCanvas';
import { DeferredIntelligenceCenterpiece } from './DeferredIntelligenceCenterpiece';
import { observeCenterpieceEntry } from './deferredCenterpieceObserver';
import { LandingPage } from '../../pages/LandingPage';
import type { ProductWithPrices } from '../../types';

const sampleProducts: ProductWithPrices[] = [
  {
    id: 'p-1',
    name: 'Studio Monitor Pro',
    brand: 'AudioTech',
    category: 'Electronics',
    description: 'Reference monitor',
    imageUrl: '/products/monitor.svg',
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-01T00:00:00Z',
    prices: [
      {
        id: 'pr-1',
        productId: 'p-1',
        sellerId: 's-1',
        currentPrice: 299.99,
        originalPrice: 349.99,
        discountPercentage: 14.29,
        productUrl: 'https://example.com/p-1',
        lastUpdated: '2026-12-01T00:00:00Z',
      },
    ],
  },
];

describe('WU-12 Orbital Intelligence Hub Centerpiece', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('renders 2D fallback centerpiece with deep-space styling and real product signals', () => {
    const html = renderToString(
      React.createElement(Intelligence2DFallbackCenterpiece, {
        products: sampleProducts,
        reducedMotion: false,
      })
    );

    expect(html).toContain('data-testid="intelligence-2d-centerpiece"');
    expect(html).toContain('Orbital Intelligence Hub');
    expect(html).toContain('PricePilot');
    expect(html).toContain('Studio Monitor Pro');
    expect(html).toContain('bg-[var(--glass-bg)]');
    expect(html).toContain('animate-[spin_');
  });

  it('disables orbital spin animations when reducedMotion is enabled', () => {
    const html = renderToString(
      React.createElement(Intelligence2DFallbackCenterpiece, {
        products: sampleProducts,
        reducedMotion: true,
        reason: 'reduced-motion',
      })
    );

    expect(html).toContain('data-reduced-motion="true"');
    expect(html).toContain('data-render-reason="reduced-motion"');
    expect(html).not.toContain('animate-[spin_');
  });

  it('handles WebGL-unavailable environment gracefully without throwing', () => {
    const html = renderToString(
      React.createElement(IntelligenceCanvas, {
        products: sampleProducts,
      })
    );

    expect(html).toContain('data-testid="intelligence-2d-centerpiece"');
    expect(html).toContain('data-render-reason="webgl-unavailable"');
  });

  it('renders 2D centerpiece and does not invoke 3D module loader before viewport trigger', () => {
    const canvasLoader = vi.fn(() => Promise.resolve({ default: IntelligenceCanvas }));

    const html = renderToString(
      React.createElement(DeferredIntelligenceCenterpiece, {
        products: sampleProducts,
        canvasLoader,
      })
    );

    expect(html).toContain('data-testid="deferred-intelligence-centerpiece"');
    expect(html).toContain('data-3d-triggered="false"');
    expect(html).toContain('data-testid="intelligence-2d-centerpiece"');
    expect(canvasLoader).not.toHaveBeenCalled();
  });

  it('triggers 3D load only after IntersectionObserver reports intersection and cleans up observer', () => {
    let observerCallback: IntersectionObserverCallback = () => {};
    const observeMock = vi.fn();
    const disconnectMock = vi.fn();

    class MockIntersectionObserver {
      constructor(cb: IntersectionObserverCallback) {
        observerCallback = cb;
      }
      observe = observeMock;
      disconnect = disconnectMock;
      unobserve = vi.fn();
      takeRecords = vi.fn(() => []);
      root = null;
      rootMargin = '200px 0px';
      thresholds = [0.01];
    }

    vi.stubGlobal('IntersectionObserver', MockIntersectionObserver);

    const onEnter = vi.fn();
    const fakeElement = {} as Element;
    const cleanup = observeCenterpieceEntry(fakeElement, onEnter, {
      rootMargin: '200px 0px',
      reducedMotion: false,
    });

    expect(observeMock).toHaveBeenCalledWith(fakeElement);
    expect(onEnter).not.toHaveBeenCalled();

    // Non-intersecting entry must NOT trigger 3D load
    observerCallback([{ isIntersecting: false } as IntersectionObserverEntry], {} as IntersectionObserver);
    expect(onEnter).not.toHaveBeenCalled();
    expect(disconnectMock).not.toHaveBeenCalled();

    // Intersecting entry triggers 3D load once and disconnects observer
    observerCallback([{ isIntersecting: true } as IntersectionObserverEntry], {} as IntersectionObserver);
    expect(onEnter).toHaveBeenCalledTimes(1);
    expect(disconnectMock).toHaveBeenCalledTimes(1);

    cleanup();
    expect(disconnectMock).toHaveBeenCalledTimes(2);
  });

  it('does not observe or trigger 3D module load when reducedMotion is enabled', () => {
    const observerCtor = vi.fn();
    vi.stubGlobal('IntersectionObserver', observerCtor);

    const canvasLoader = vi.fn(() => Promise.resolve({ default: IntelligenceCanvas }));
    const onEnter = vi.fn();
    const cleanup = observeCenterpieceEntry({} as Element, onEnter, { reducedMotion: true });

    expect(observerCtor).not.toHaveBeenCalled();
    expect(onEnter).not.toHaveBeenCalled();
    cleanup();

    const html = renderToString(
      React.createElement(DeferredIntelligenceCenterpiece, {
        products: sampleProducts,
        reducedMotion: true,
        canvasLoader,
      })
    );
    expect(html).toContain('data-3d-triggered="false"');
    expect(html).toContain('data-render-reason="reduced-motion"');
    expect(canvasLoader).not.toHaveBeenCalled();
  });

  it('integrates DeferredIntelligenceCenterpiece into LandingPage with 2D initial render', () => {
    const html = renderToString(
      React.createElement(
        MemoryRouter,
        null,
        React.createElement(LandingPage)
      )
    );

    expect(html).toContain('Find the Best');
    expect(html).toContain('data-testid="deferred-intelligence-centerpiece"');
    expect(html).toContain('data-3d-triggered="false"');
    expect(html).toContain('Orbital Intelligence Hub');
    expect(html).toContain('Trending on PricePilot.');
  });
});
