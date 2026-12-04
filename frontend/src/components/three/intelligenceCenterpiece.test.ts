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

  it('defers 1440x900 initial partial visibility, ignores 1px downward and upward scrolls, and triggers on meaningful downward approach with cleanup', () => {
    let observerCallback: IntersectionObserverCallback = () => {};
    const observeMock = vi.fn();
    const disconnectMock = vi.fn();
    const scrollListeners: Array<() => void> = [];

    class MockIntersectionObserver {
      constructor(cb: IntersectionObserverCallback) {
        observerCallback = cb;
      }
      observe = observeMock;
      disconnect = disconnectMock;
      unobserve = vi.fn();
      takeRecords = vi.fn(() => []);
      root = null;
      rootMargin = '100px 0px';
      thresholds = [0.05, 0.75];
    }

    let mockScrollY = 0;
    const mockWindow = {
      get scrollY() {
        return mockScrollY;
      },
      addEventListener: vi.fn((event: string, cb: () => void) => {
        if (event === 'scroll') scrollListeners.push(cb);
      }),
      removeEventListener: vi.fn(),
    };

    vi.stubGlobal('IntersectionObserver', MockIntersectionObserver);
    vi.stubGlobal('window', mockWindow);

    const onEnter = vi.fn();
    const fakeElement = {} as Element;
    const cleanup = observeCenterpieceEntry(fakeElement, onEnter, {
      rootMargin: '100px 0px',
      reducedMotion: false,
    });

    expect(observeMock).toHaveBeenCalledWith(fakeElement);
    expect(onEnter).not.toHaveBeenCalled();

    // 1. Initial 1440x900 desktop viewport: centerpiece top edge is visible (ratio 0.34 < 0.75), scrollY = 0
    observerCallback(
      [{ isIntersecting: true, intersectionRatio: 0.34 } as IntersectionObserverEntry],
      {} as IntersectionObserver
    );
    expect(onEnter).not.toHaveBeenCalled();
    expect(disconnectMock).not.toHaveBeenCalled();

    // 2. One-pixel downward movement must NOT trigger
    mockScrollY = 1;
    scrollListeners.forEach((cb) => cb());
    expect(onEnter).not.toHaveBeenCalled();

    // 4. Upward scrolling (even after prior scroll) must NOT trigger
    mockScrollY = 90;
    mockScrollY = 50; // net upward relative to 90 if seen at 90; test explicit upward reversal:
    // First simulate user at scrollY=40, then scroll upward to scrollY=10
    mockScrollY = 40;
    scrollListeners.forEach((cb) => cb());
    expect(onEnter).not.toHaveBeenCalled();
    mockScrollY = 10;
    scrollListeners.forEach((cb) => cb());
    expect(onEnter).not.toHaveBeenCalled();

    // 3. Meaningful downward approach (>= 80px) triggers once and cleans up observer + scroll listener
    mockScrollY = 120;
    scrollListeners.forEach((cb) => cb());
    expect(onEnter).toHaveBeenCalledTimes(1);
    expect(disconnectMock).toHaveBeenCalledTimes(1);
    expect(mockWindow.removeEventListener).toHaveBeenCalledWith('scroll', expect.any(Function));

    // 8. Explicit cleanup also disconnects cleanly
    cleanup();
    expect(disconnectMock).toHaveBeenCalledTimes(2);
  });

  it('does NOT trigger on upward scroll even when scrollY >= 80', () => {
    let observerCallback: IntersectionObserverCallback = () => {};
    const scrollListeners: Array<() => void> = [];

    class MockIntersectionObserver {
      constructor(cb: IntersectionObserverCallback) {
        observerCallback = cb;
      }
      observe = vi.fn();
      disconnect = vi.fn();
      unobserve = vi.fn();
      takeRecords = vi.fn(() => []);
      root = null;
      rootMargin = '100px 0px';
      thresholds = [0.05, 0.75];
    }

    let mockScrollY = 300;
    vi.stubGlobal('IntersectionObserver', MockIntersectionObserver);
    vi.stubGlobal('window', {
      get scrollY() {
        return mockScrollY;
      },
      addEventListener: vi.fn((event: string, cb: () => void) => {
        if (event === 'scroll') scrollListeners.push(cb);
      }),
      removeEventListener: vi.fn(),
    });

    const onEnter = vi.fn();
    observeCenterpieceEntry({} as Element, onEnter);

    // Centerpiece enters while user is scrolling upward from 300 -> 200
    mockScrollY = 200;
    scrollListeners.forEach((cb) => cb());
    observerCallback(
      [{ isIntersecting: true, intersectionRatio: 0.34 } as IntersectionObserverEntry],
      {} as IntersectionObserver
    );
    expect(onEnter).not.toHaveBeenCalled();
  });

  it('triggers below-viewport approach on mobile/short viewports even when intersectionRatio < 0.75', () => {
    let observerCallback: IntersectionObserverCallback = () => {};
    const disconnectMock = vi.fn();

    class MockIntersectionObserver {
      constructor(cb: IntersectionObserverCallback) {
        observerCallback = cb;
      }
      observe = vi.fn();
      disconnect = disconnectMock;
      unobserve = vi.fn();
      takeRecords = vi.fn(() => []);
      root = null;
      rootMargin = '100px 0px';
      thresholds = [0.05, 0.75];
    }

    let mockScrollY = 0;
    vi.stubGlobal('IntersectionObserver', MockIntersectionObserver);
    vi.stubGlobal('window', {
      get scrollY() {
        return mockScrollY;
      },
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    });

    const onEnter = vi.fn();
    observeCenterpieceEntry({} as Element, onEnter);

    // Initially below viewport
    observerCallback(
      [{ isIntersecting: false, intersectionRatio: 0 } as IntersectionObserverEntry],
      {} as IntersectionObserver
    );
    expect(onEnter).not.toHaveBeenCalled();

    // User scrolls down and centerpiece enters rootMargin with modest ratio (0.10)
    mockScrollY = 400;
    observerCallback(
      [{ isIntersecting: true, intersectionRatio: 0.1 } as IntersectionObserverEntry],
      {} as IntersectionObserver
    );
    expect(onEnter).toHaveBeenCalledTimes(1);
    expect(disconnectMock).toHaveBeenCalledTimes(1);
  });

  it('triggers 3D load immediately if centerpiece is >= 75% visible in viewport', () => {
    let observerCallback: IntersectionObserverCallback = () => {};
    const disconnectMock = vi.fn();

    class MockIntersectionObserver {
      constructor(cb: IntersectionObserverCallback) {
        observerCallback = cb;
      }
      observe = vi.fn();
      disconnect = disconnectMock;
      unobserve = vi.fn();
      takeRecords = vi.fn(() => []);
      root = null;
      rootMargin = '100px 0px';
      thresholds = [0.05, 0.75];
    }

    vi.stubGlobal('IntersectionObserver', MockIntersectionObserver);
    vi.stubGlobal('window', { scrollY: 0, addEventListener: vi.fn(), removeEventListener: vi.fn() });

    const onEnter = vi.fn();
    observeCenterpieceEntry({} as Element, onEnter);

    observerCallback(
      [{ isIntersecting: true, intersectionRatio: 0.8 } as IntersectionObserverEntry],
      {} as IntersectionObserver
    );
    expect(onEnter).toHaveBeenCalledTimes(1);
    expect(disconnectMock).toHaveBeenCalledTimes(1);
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
