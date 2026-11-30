import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { apiService, apiClient, getApiBaseUrl, isPredictiveDemoAllowed, demoShoppingPlansStore } from './api';
import { getDemoPredictiveIntelligence } from '../fixtures/predictiveFixtures';

describe('getApiBaseUrl configuration and normalization', () => {
  it('falls back to default localhost URL when no environment variables are set', () => {
    expect(getApiBaseUrl({})).toBe('http://localhost:8080/api/v1');
  });

  it('normalizes VITE_API_URL by appending /api/v1 when given root backend origin', () => {
    expect(getApiBaseUrl({ VITE_API_URL: 'https://pricepilot-backend-4sxk.onrender.com' }))
      .toBe('https://pricepilot-backend-4sxk.onrender.com/api/v1');
  });

  it('handles trailing slashes on VITE_API_URL cleanly', () => {
    expect(getApiBaseUrl({ VITE_API_URL: 'https://pricepilot-backend-4sxk.onrender.com/' }))
      .toBe('https://pricepilot-backend-4sxk.onrender.com/api/v1');
  });

  it('preserves VITE_API_URL when /api/v1 is already present', () => {
    expect(getApiBaseUrl({ VITE_API_URL: 'https://pricepilot-backend-4sxk.onrender.com/api/v1' }))
      .toBe('https://pricepilot-backend-4sxk.onrender.com/api/v1');
  });

  it('supports legacy VITE_API_BASE_URL fallback', () => {
    expect(getApiBaseUrl({ VITE_API_BASE_URL: 'https://custom-api.com/api/v1/' }))
      .toBe('https://custom-api.com/api/v1');
  });
});

describe('apiService Watchlist Error Parsing', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    
    // Mock localStorage since we are running in a Node environment under Vitest
    const store: Record<string, string> = {};
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => store[key] || null,
      setItem: (key: string, value: string) => { store[key] = value; },
      removeItem: (key: string) => { delete store[key]; },
      clear: () => { for (const key in store) delete store[key]; },
      length: 0,
      key: (index: number) => Object.keys(store)[index] || null
    });
  });

  it('should format localized createWatchlist error message using details payload instead of regex', async () => {
    const errorResponse = {
      response: {
        status: 400,
        data: {
          message: 'Target price must be less than the current best price.',
          code: 'INVALID_TARGET_PRICE',
          details: {
            currentBestPrice: 1099.00,
            currency: 'USD'
          }
        }
      }
    };

    const postSpy = vi.spyOn(apiClient, 'post').mockRejectedValue(errorResponse);

    await expect(apiService.createWatchlist('p1', 1200))
      .rejects.toThrow('Target price must be less than the current best price. (₹87,920)');

    expect(postSpy).toHaveBeenCalled();
  });

  it('should format localized updateWatchlist error message using details payload instead of regex', async () => {
    const errorResponse = {
      response: {
        status: 400,
        data: {
          message: 'Target price must be less than the current best price.',
          code: 'INVALID_TARGET_PRICE',
          details: {
            currentBestPrice: 1099.00,
            currency: 'USD'
          }
        }
      }
    };

    const putSpy = vi.spyOn(apiClient, 'put').mockRejectedValue(errorResponse);

    await expect(apiService.updateWatchlist('w1', 1200))
      .rejects.toThrow('Target price must be less than the current best price. (₹87,920)');

    expect(putSpy).toHaveBeenCalled();
  });
});

describe('apiService.checkHealth real backend propagation', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('returns authentic payload when backend health check succeeds', async () => {
    const healthPayload = {
      status: 'UP',
      database: 'UP',
      cache: 'UP_IN_MEMORY',
      ai_service: 'STANDBY_DETERMINISTIC'
    };

    const getSpy = vi.spyOn(apiClient, 'get').mockResolvedValue({ data: healthPayload });

    const result = await apiService.checkHealth();
    expect(result).toEqual(healthPayload);
    expect(result.status).toBe('UP');
    expect(getSpy).toHaveBeenCalledWith('/health');
  });

  it('rejects and does NOT return synthetic UP status when backend health check fails', async () => {
    const networkError = new Error('Network Error / Backend Outage');
    vi.spyOn(apiClient, 'get').mockRejectedValue(networkError);

    await expect(apiService.checkHealth()).rejects.toThrow('Network Error / Backend Outage');
  });

  it('rejects when backend returns 503 SERVICE UNAVAILABLE', async () => {
    const error503 = {
      response: {
        status: 503,
        data: { status: 'DOWN', database: 'DOWN' }
      },
      message: 'Request failed with status code 503'
    };
    vi.spyOn(apiClient, 'get').mockRejectedValue(error503);

    await expect(apiService.checkHealth()).rejects.toMatchObject({
      response: { status: 503, data: { status: 'DOWN', database: 'DOWN' } }
    });
  });
});

describe('apiService.getPredictiveIntelligence fallback isolation & production safety (ADR-17)', () => {
  const originalMode = import.meta.env.MODE;
  const originalDev = import.meta.env.DEV;
  const originalProd = import.meta.env.PROD;
  const originalDemoFlag = import.meta.env.VITE_ENABLE_DEMO_FIXTURES;

  beforeEach(() => {
    vi.restoreAllMocks();
    (import.meta.env as Record<string, unknown>).MODE = 'development';
    (import.meta.env as Record<string, unknown>).DEV = true;
    (import.meta.env as Record<string, unknown>).PROD = false;
    (import.meta.env as Record<string, unknown>).VITE_ENABLE_DEMO_FIXTURES = undefined;
  });

  afterEach(() => {
    (import.meta.env as Record<string, unknown>).MODE = originalMode;
    (import.meta.env as Record<string, unknown>).DEV = originalDev;
    (import.meta.env as Record<string, unknown>).PROD = originalProd;
    (import.meta.env as Record<string, unknown>).VITE_ENABLE_DEMO_FIXTURES = originalDemoFlag;
  });

  describe('Production safety policy', () => {
    it('strictly forbids mock data in production even when ?demo=true query param is present', async () => {
      // Simulate production environment
      (import.meta.env as Record<string, unknown>).MODE = 'production';
      (import.meta.env as Record<string, unknown>).DEV = false;
      (import.meta.env as Record<string, unknown>).PROD = true;

      // Mock window location with ?demo=true
      const originalWindow = globalThis.window;
      globalThis.window = {
        location: { search: '?demo=true' }
      } as unknown as Window & typeof globalThis;

      expect(isPredictiveDemoAllowed()).toBe(false);

      vi.spyOn(apiClient, 'get').mockRejectedValue(new Error('Production 500 error'));
      await expect(apiService.getPredictiveIntelligence('sony-wh-1000xm5')).rejects.toThrow('Production 500 error');

      globalThis.window = originalWindow;
    });

    it('strictly forbids mock data in production even when options.allowDemo is true', async () => {
      (import.meta.env as Record<string, unknown>).MODE = 'production';
      (import.meta.env as Record<string, unknown>).DEV = false;
      (import.meta.env as Record<string, unknown>).PROD = true;

      expect(isPredictiveDemoAllowed(true)).toBe(false);

      vi.spyOn(apiClient, 'get').mockRejectedValue(new Error('Live service unavailable'));
      await expect(
        apiService.getPredictiveIntelligence('sony-wh-1000xm5', { allowDemo: true })
      ).rejects.toThrow('Live service unavailable');
    });

    it('allows demo fixtures in production only when VITE_ENABLE_DEMO_FIXTURES is explicitly enabled', async () => {
      (import.meta.env as Record<string, unknown>).MODE = 'production';
      (import.meta.env as Record<string, unknown>).DEV = false;
      (import.meta.env as Record<string, unknown>).PROD = true;
      (import.meta.env as Record<string, unknown>).VITE_ENABLE_DEMO_FIXTURES = 'true';

      expect(isPredictiveDemoAllowed(true)).toBe(true);

      vi.spyOn(apiClient, 'get').mockRejectedValue(new Error('Endpoint down'));
      const res = await apiService.getPredictiveIntelligence('sony-wh-1000xm5', { allowDemo: true });
      expect(res.productId).toBe('sony-wh-1000xm5');
      expect(res.isSimulated).toBe(true);
    });
  });

  describe('Development opt-in behavior', () => {
    it('rejects and does NOT return demo fixtures in dev without explicit opt-in', async () => {
      vi.spyOn(apiClient, 'get').mockRejectedValue(new Error('500 Internal Server Error'));

      await expect(apiService.getPredictiveIntelligence('sony-wh-1000xm5')).rejects.toThrow('500 Internal Server Error');
    });

    it('returns explicit demo fixture in dev when options.allowDemo is true and live endpoint fails', async () => {
      vi.spyOn(apiClient, 'get').mockRejectedValue(new Error('Endpoint down'));

      const res = await apiService.getPredictiveIntelligence('sony-wh-1000xm5', { allowDemo: true });
      expect(res).toBeDefined();
      expect(res.productId).toBe('sony-wh-1000xm5');
      expect(res.isSimulated).toBe(true);
    });

    it('returns explicit demo fixture in dev when ?demo=true query param is present and live endpoint fails', async () => {
      const originalWindow = globalThis.window;
      globalThis.window = {
        location: { search: '?demo=true' }
      } as unknown as Window & typeof globalThis;

      vi.spyOn(apiClient, 'get').mockRejectedValue(new Error('Endpoint down'));

      const res = await apiService.getPredictiveIntelligence('sony-wh-1000xm5');
      expect(res).toBeDefined();
      expect(res.productId).toBe('sony-wh-1000xm5');
      expect(res.isSimulated).toBe(true);

      globalThis.window = originalWindow;
    });

    it('preserves authentic backend response with isSimulated false when live endpoint succeeds', async () => {
      const liveData = {
        productId: 'real-prod-1',
        productName: 'Real Product',
        currentPrice: 299,
        historicalObservations: [{ observationDate: '2026-11-20', listedPrice: 299 }],
        isSimulated: false,
      };
      vi.spyOn(apiClient, 'get').mockResolvedValue({ data: liveData });

      const res = await apiService.getPredictiveIntelligence('real-prod-1', { allowDemo: true });
      expect(res.productId).toBe('real-prod-1');
      expect(res.isSimulated).toBe(false);
    });
  });

  describe('Predictive demo fixture semantics (WU-14)', () => {
    it('scales forecast points from verified baseline price when provided', () => {
      const fixture = getDemoPredictiveIntelligence('prod-custom', 400.00);
      expect(fixture.productId).toBe('prod-custom');
      expect(fixture.isSimulated).toBe(true);
      expect(fixture.simulationScenarios?.buyNowPrice).toBe(400.00);
      expect(fixture.forecastPoints?.[0]?.price).toBe(400.00);
    });

    it('does NOT silently substitute $299.99 when baseline price is missing; returns generic demonstration fixture', () => {
      const fixture = getDemoPredictiveIntelligence('prod-no-price');
      expect(fixture.productId).toBe('prod-no-price');
      expect(fixture.isSimulated).toBe(true);
      // Confirms generic demonstration labeling instead of silent substitution
      expect(fixture.message).toContain('Generic Demonstration');
      expect(fixture.timingDecision?.reasoning).toContain('Generic synthetic demonstration');
    });

    it('ensures all historical observations use synthetic provenance labels', () => {
      const fixture = getDemoPredictiveIntelligence('prod-provenance', 250);
      for (const pt of fixture.historicalPoints) {
        if (pt.provenance) {
          expect(pt.provenance).toMatch(/^Synthetic/);
        }
      }
    });
  });

  describe('Memory-only demo shopping plans store explicit initialization (ADR-11, ADR-17)', () => {
    beforeEach(() => {
      demoShoppingPlansStore.reset();
    });

    it('rejects reads before init()', () => {
      expect(() => demoShoppingPlansStore.getPlans()).toThrow(
        'Demo shopping plans store has not been initialized'
      );
      expect(() => demoShoppingPlansStore.getPlan('plan-1')).toThrow(
        'Demo shopping plans store has not been initialized'
      );
    });

    it('rejects mutations before init()', () => {
      expect(() =>
        demoShoppingPlansStore.createPlan({
          title: 'Uninitialized Plan',
          category: 'Audio',
          maxBudget: 500,
          currency: 'USD',
        })
      ).toThrow('Demo shopping plans store has not been initialized');

      expect(() =>
        demoShoppingPlansStore.updatePlan('plan-1', { maxBudget: 600 })
      ).toThrow('Demo shopping plans store has not been initialized');

      expect(() => demoShoppingPlansStore.deletePlan('plan-1')).toThrow(
        'Demo shopping plans store has not been initialized'
      );

      expect(() =>
        demoShoppingPlansStore.addItem('plan-1', {
          productName: 'Item',
          priority: 'MEDIUM',
        })
      ).toThrow('Demo shopping plans store has not been initialized');

      expect(() =>
        demoShoppingPlansStore.updateItem('plan-1', 'item-1', { status: 'PURCHASED' })
      ).toThrow('Demo shopping plans store has not been initialized');

      expect(() => demoShoppingPlansStore.removeItem('plan-1', 'item-1')).toThrow(
        'Demo shopping plans store has not been initialized'
      );
    });

    it('enables normal demo-store operations after init()', () => {
      const plans = demoShoppingPlansStore.init();
      expect(plans.length).toBeGreaterThanOrEqual(1);

      const created = demoShoppingPlansStore.createPlan({
        title: 'Initialized Sandbox Plan',
        category: 'Electronics',
        maxBudget: 750,
        currency: 'USD',
      });
      expect(created.id).toBeDefined();
      expect(demoShoppingPlansStore.getPlan(created.id).title).toBe('Initialized Sandbox Plan');
    });

    it('reset() disables operations again until next init()', () => {
      demoShoppingPlansStore.init();
      expect(demoShoppingPlansStore.getPlans().length).toBeGreaterThan(0);

      demoShoppingPlansStore.reset();
      expect(() => demoShoppingPlansStore.getPlans()).toThrow(
        'Demo shopping plans store has not been initialized'
      );
      expect(() =>
        demoShoppingPlansStore.createPlan({
          title: 'Post-Reset Plan',
          category: 'Electronics',
          maxBudget: 500,
          currency: 'USD',
        })
      ).toThrow('Demo shopping plans store has not been initialized');
    });

    it('re-entering demo sandbox initializes a fresh default state', () => {
      demoShoppingPlansStore.init();
      demoShoppingPlansStore.createPlan({
        title: 'Transient Plan',
        category: 'Audio',
        maxBudget: 1000,
        currency: 'USD',
      });
      expect(demoShoppingPlansStore.getPlans().some(p => p.title === 'Transient Plan')).toBe(true);

      demoShoppingPlansStore.reset();
      const freshPlans = demoShoppingPlansStore.init();
      expect(freshPlans.some(p => p.title === 'Transient Plan')).toBe(false);
      expect(freshPlans.length).toBe(2);
    });

    it('operates genuinely in memory without reading or writing to localStorage', () => {
      const setSpy = vi.spyOn(localStorage, 'setItem');
      const getSpy = vi.spyOn(localStorage, 'getItem');

      demoShoppingPlansStore.init();
      demoShoppingPlansStore.createPlan({
        title: 'Memory Test Plan',
        category: 'Audio',
        maxBudget: 600,
        currency: 'USD',
      });

      expect(setSpy).not.toHaveBeenCalled();
      expect(getSpy).not.toHaveBeenCalled();
    });
  });
});
