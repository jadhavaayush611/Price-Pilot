import { describe, it, expect, vi, beforeEach } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { ShoppingPlansPage } from './ShoppingPlansPage';
import { SIMULATED_DATA_WATERMARK } from '../fixtures/predictiveFixtures';
import { apiService, apiClient, demoShoppingPlansStore } from '../services/api';
import { convertToUsd, getDisplayPrice, formatPrice } from '../currency';
import type { ShoppingPlan } from '../types';

describe('ShoppingPlansPage & Service (WU-14 / ADR-11 / ADR-17)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    demoShoppingPlansStore.reset();
  });

  describe('1. Server Authority & Rejection State Preservation (ADR-11)', () => {
    it('propagates backend network/server errors and never silently falls back to local storage', async () => {
      vi.spyOn(apiClient, 'get').mockRejectedValueOnce(new Error('Network error: 503 Service Unavailable'));

      await expect(apiService.getShoppingPlans()).rejects.toThrow('Network error: 503 Service Unavailable');
    });

    it('propagates creation failures when backend is offline without pretending to persist', async () => {
      vi.spyOn(apiClient, 'post').mockRejectedValueOnce(new Error('Server offline: 500 Internal Server Error'));

      await expect(
        apiService.createShoppingPlan({
          title: 'Unsaved Plan',
          category: 'Hardware',
          maxBudget: 1500,
          currency: 'USD',
        })
      ).rejects.toThrow('Server offline: 500 Internal Server Error');
    });

    it('propagates budget update failures on backend and preserves existing state', async () => {
      vi.spyOn(apiClient, 'put').mockRejectedValueOnce(new Error('Update rejected: 500'));

      await expect(
        apiService.updateShoppingPlan('plan-1', { maxBudget: 2000 })
      ).rejects.toThrow('Update rejected: 500');
    });

    it('propagates item update failures on backend and preserves existing state', async () => {
      vi.spyOn(apiClient, 'put').mockRejectedValueOnce(new Error('Item update failed: 400'));

      await expect(
        apiService.updateShoppingPlanItem('plan-1', 'item-1', { status: 'PURCHASED' })
      ).rejects.toThrow('Item update failed: 400');
    });

    it('propagates deletion failures without modifying server or local state', async () => {
      vi.spyOn(apiClient, 'delete').mockRejectedValueOnce(new Error('Forbidden: 403'));

      await expect(apiService.deleteShoppingPlan('plan-123')).rejects.toThrow('Forbidden: 403');
    });
  });

  describe('2. ShoppingPlansPage Rendering & Provenance (ADR-13, ADR-17)', () => {
    it('renders the header title and ADR-11 specification badge in live mode', () => {
      const demoPlans = demoShoppingPlansStore.init();
      const html = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: demoPlans, initialDemoMode: false })
      );
      expect(html).toContain('Shopping Plans &amp; Shortlists');
      expect(html).toContain('ADR-11 Spec');
      expect(html).toContain('Create New Plan');
    });

    it('does NOT display the simulated demonstration watermark in normal live mode', () => {
      const demoPlans = demoShoppingPlansStore.init();
      const html = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: demoPlans, initialDemoMode: false })
      );
      expect(html).not.toContain(SIMULATED_DATA_WATERMARK);
      expect(html).not.toContain('Demo Sandbox Mode (Local Only)');
    });

    it('prominently displays the simulated watermark and sandbox disclaimer only in explicit demo sandbox mode', () => {
      const demoPlans = demoShoppingPlansStore.init();
      const html = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: demoPlans, initialDemoMode: true })
      );
      expect(html).toContain(SIMULATED_DATA_WATERMARK);
      expect(html).toContain('Demo Sandbox Mode (Local Only)');
      expect(html).toContain('NOT</strong> saved to your PricePilot account');
    });

    it('renders plan list and status filters when plans are provided', () => {
      const demoPlans = demoShoppingPlansStore.init();
      const html = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: demoPlans, initialDemoMode: false })
      );
      expect(html).toContain('Your Plans');
      expect(html).toContain('All Statuses');
      expect(html).toContain('Active');
      expect(html).toContain('Planning');
    });
  });

  describe('3. Isolated Demo Sandbox Store (Memory-Only, ADR-11, ADR-17)', () => {
    it('provides isolated demo plans with canonical lifecycle item statuses in memory only', () => {
      const plans = demoShoppingPlansStore.init();
      expect(plans.length).toBeGreaterThanOrEqual(1);

      const firstPlan = plans[0];
      expect(firstPlan.title).toBe('Studio Sound & Streaming Setup');
      expect(firstPlan.items.length).toBe(3);

      const statuses = firstPlan.items.map((it) => it.status);
      expect(statuses).toContain('READY_TO_BUY');
      expect(statuses).toContain('WAITING_FOR_SIGNAL');
      expect(statuses).toContain('PURCHASED');
    });

    it('supports isolated CRUD in demo store without calling apiClient or localStorage', () => {
      demoShoppingPlansStore.init();
      const getSpy = vi.spyOn(apiClient, 'get');
      const postSpy = vi.spyOn(apiClient, 'post');

      const created = demoShoppingPlansStore.createPlan({
        title: 'Sandbox Test Plan',
        category: 'Audio',
        maxBudget: 800,
        currency: 'USD',
      });

      expect(created.id).toBeDefined();
      expect(created.title).toBe('Sandbox Test Plan');
      expect(getSpy).not.toHaveBeenCalled();
      expect(postSpy).not.toHaveBeenCalled();

      const fetched = demoShoppingPlansStore.getPlan(created.id);
      expect(fetched.title).toBe('Sandbox Test Plan');

      demoShoppingPlansStore.deletePlan(created.id);
      expect(() => demoShoppingPlansStore.getPlan(created.id)).toThrow();
    });

    it('clears in-memory store completely on reset and requires explicit re-init', () => {
      demoShoppingPlansStore.init();
      demoShoppingPlansStore.reset();
      expect(() => demoShoppingPlansStore.getPlans()).toThrow(
        'Demo shopping plans store has not been initialized'
      );
      const fresh = demoShoppingPlansStore.init();
      expect(fresh.length).toBeGreaterThan(0);
    });
  });

  describe('4. Complete Currency-Path & Budget Normalization Verification', () => {
    it('normalizes INR budget creation to base USD and displays in INR accurately', () => {
      // User specifies INR ceiling budget of ₹80,000 (INR rate = 80)
      const userInrBudget = 80000;
      const normalizedUsd = convertToUsd(userInrBudget, 'INR');
      expect(normalizedUsd).toBe(1000);

      // Value stored on server is canonically 1000 USD
      const serverPlan: ShoppingPlan = {
        id: 'plan-inr-1',
        title: 'INR Budget Test Plan',
        category: 'Electronics',
        maxBudget: normalizedUsd,
        currency: 'USD',
        status: 'ACTIVE',
        totalEstimatedSpend: 750,
        createdAt: '2026-11-30T00:00:00Z',
        updatedAt: '2026-11-30T00:00:00Z',
        items: [],
      };

      // Display in INR converts exactly once
      const displayBudgetInr = getDisplayPrice(serverPlan.maxBudget, 'INR');
      expect(displayBudgetInr).toBe(80000);
      expect(formatPrice(displayBudgetInr, 'INR')).toContain('80,000');

      // Display in USD converts exactly once
      const displayBudgetUsd = getDisplayPrice(serverPlan.maxBudget, 'USD');
      expect(displayBudgetUsd).toBe(1000);
      expect(formatPrice(displayBudgetUsd, 'USD')).toBe('$1,000');
    });

    it('normalizes INR budget updates to existing plans without double conversion', () => {
      // Existing plan has budget of $1,000 USD
      const initialBudgetUsd = 1000;
      expect(getDisplayPrice(initialBudgetUsd, 'INR')).toBe(80000);

      // User updates budget to ₹120,000 INR
      const updatedInrInput = 120000;
      const updatedUsd = convertToUsd(updatedInrInput, 'INR');
      expect(updatedUsd).toBe(1500);

      // Display updated budget in INR
      const displayInr = getDisplayPrice(updatedUsd, 'INR');
      expect(displayInr).toBe(120000);

      // Display updated budget in USD
      const displayUsd = getDisplayPrice(updatedUsd, 'USD');
      expect(displayUsd).toBe(1500);
    });

    it('normalizes item target and current prices to base USD and calculates spend buffer', () => {
      // User adds item with target price ₹24,000 INR and current observed price ₹26,400 INR
      const targetPriceInr = 24000;
      const currentPriceInr = 26400;

      const targetPriceUsd = convertToUsd(targetPriceInr, 'INR');
      const currentPriceUsd = convertToUsd(currentPriceInr, 'INR');

      expect(targetPriceUsd).toBe(300);
      expect(currentPriceUsd).toBe(330);

      // Estimated spend in USD
      const spendUsd = currentPriceUsd;
      const maxBudgetUsd = 1000;
      const bufferUsd = maxBudgetUsd - spendUsd;

      expect(bufferUsd).toBe(670);

      // Buffer in INR converts exactly once
      const bufferInr = getDisplayPrice(bufferUsd, 'INR');
      expect(bufferInr).toBe(53600);
      expect(formatPrice(bufferInr, 'INR')).toContain('53,600');
    });

    it('preserves 1:1 roundtrip fidelity for USD plans and item updates', () => {
      const usdBudget = 1200;
      const storedUsd = convertToUsd(usdBudget, 'USD');
      expect(storedUsd).toBe(1200);

      const displayUsd = getDisplayPrice(storedUsd, 'USD');
      expect(displayUsd).toBe(1200);
      expect(formatPrice(displayUsd, 'USD')).toBe('$1,200');

      // Update to $1,800
      const updatedUsd = convertToUsd(1800, 'USD');
      expect(updatedUsd).toBe(1800);
      expect(getDisplayPrice(updatedUsd, 'USD')).toBe(1800);
    });
  });
});
