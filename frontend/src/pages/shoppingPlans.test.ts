import { describe, it, expect, vi, beforeEach } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { ShoppingPlansPage } from './ShoppingPlansPage';
import { SIMULATED_DATA_WATERMARK } from '../fixtures/predictiveFixtures';
import { apiService, apiClient, demoShoppingPlansStore } from '../services/api';
import { convertToUsd, getDisplayPrice, formatPrice } from '../currency';
import type { PaginatedShoppingPlansResponse, ShoppingPlan } from '../types';

describe('ShoppingPlansPage & Service (WU-14 / WU-09 / ADR-11 / ADR-17)', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    demoShoppingPlansStore.reset();
  });

  describe('1. WU-09 Contract Alignment & Server Authority (ADR-11)', () => {
    it('unwraps Spring Data Page<ShoppingPlanResponse> from GET /shopping-plans', async () => {
      const pagePayload: PaginatedShoppingPlansResponse = {
        content: [
          {
            id: 'plan-1',
            name: 'Workstation Upgrade',
            description: 'Q4 desk setup',
            budgetLimit: 1800,
            currency: 'USD',
            status: 'ACTIVE',
            items: [],
            totalEstimatedCost: 0,
            totalExpectedSavings: 0,
            createdAt: '2026-12-01T00:00:00Z',
            updatedAt: '2026-12-01T00:00:00Z',
          },
        ],
        totalElements: 1,
        totalPages: 1,
        number: 0,
        size: 20,
      };
      const getSpy = vi.spyOn(apiClient, 'get').mockResolvedValueOnce({ data: pagePayload });

      const plans = await apiService.getShoppingPlans();
      expect(getSpy).toHaveBeenCalledWith('/shopping-plans', { params: undefined });
      expect(plans).toHaveLength(1);
      expect(plans[0].name).toBe('Workstation Upgrade');
      expect(plans[0].budgetLimit).toBe(1800);
    });

    it('propagates backend network/server errors and never silently falls back to local storage', async () => {
      vi.spyOn(apiClient, 'get').mockRejectedValueOnce(new Error('Network error: 503 Service Unavailable'));

      await expect(apiService.getShoppingPlans()).rejects.toThrow('Network error: 503 Service Unavailable');
    });

    it('propagates creation failures when backend is offline without pretending to persist', async () => {
      const postSpy = vi
        .spyOn(apiClient, 'post')
        .mockRejectedValueOnce(new Error('Server offline: 500 Internal Server Error'));

      await expect(
        apiService.createShoppingPlan({
          name: 'Unsaved Plan',
          description: 'Hardware',
          budgetLimit: 1500,
        })
      ).rejects.toThrow('Server offline: 500 Internal Server Error');

      expect(postSpy).toHaveBeenCalledWith('/shopping-plans', {
        name: 'Unsaved Plan',
        description: 'Hardware',
        budgetLimit: 1500,
      });
    });

    it('uses PATCH /shopping-plans/{id} for plan updates and ARCHIVED status transitions', async () => {
      const patchSpy = vi
        .spyOn(apiClient, 'patch')
        .mockRejectedValueOnce(new Error('Update rejected: 500'));

      await expect(
        apiService.updateShoppingPlan('plan-1', { budgetLimit: 2000, status: 'PAUSED' })
      ).rejects.toThrow('Update rejected: 500');

      expect(patchSpy).toHaveBeenCalledWith('/shopping-plans/plan-1', {
        budgetLimit: 2000,
        status: 'PAUSED',
      });

      const archivedPlan: ShoppingPlan = {
        id: 'plan-1',
        name: 'Archived Plan',
        description: null,
        budgetLimit: 2000,
        currency: 'USD',
        status: 'ARCHIVED',
        items: [],
        totalEstimatedCost: 0,
        totalExpectedSavings: 0,
        createdAt: '2026-12-01T00:00:00Z',
        updatedAt: '2026-12-01T01:00:00Z',
      };
      patchSpy.mockResolvedValueOnce({ data: archivedPlan });

      const result = await apiService.archiveShoppingPlan('plan-1');
      expect(patchSpy).toHaveBeenLastCalledWith('/shopping-plans/plan-1', { status: 'ARCHIVED' });
      expect(result.status).toBe('ARCHIVED');
    });

    it('uses POST .../purchase, DELETE .../items/{itemId}, and POST .../recalculate', async () => {
      const updatedPlan: ShoppingPlan = {
        id: 'plan-1',
        name: 'Audio Plan',
        description: null,
        budgetLimit: 1000,
        currency: 'USD',
        status: 'ACTIVE',
        items: [],
        totalEstimatedCost: 300,
        totalExpectedSavings: 20,
        createdAt: '2026-12-01T00:00:00Z',
        updatedAt: '2026-12-01T02:00:00Z',
      };

      const postSpy = vi.spyOn(apiClient, 'post').mockResolvedValue({ data: updatedPlan });
      const deleteSpy = vi.spyOn(apiClient, 'delete').mockResolvedValue({ data: updatedPlan });

      await apiService.markShoppingPlanItemPurchased('plan-1', 'item-1');
      expect(postSpy).toHaveBeenCalledWith('/shopping-plans/plan-1/items/item-1/purchase');

      await apiService.recalculateShoppingPlan('plan-1');
      expect(postSpy).toHaveBeenCalledWith('/shopping-plans/plan-1/recalculate');

      await apiService.removeShoppingPlanItem('plan-1', 'item-1');
      expect(deleteSpy).toHaveBeenCalledWith('/shopping-plans/plan-1/items/item-1');
    });

    it('calls getShoppingPlansPage, getShoppingPlan, and addShoppingPlanItem with exact WU-09 contracts', async () => {
      const plan: ShoppingPlan = {
        id: 'plan-42',
        name: 'Studio Desk',
        description: 'Monitors & arm',
        budgetLimit: 1200,
        currency: 'USD',
        status: 'ACTIVE',
        items: [],
        totalEstimatedCost: 0,
        totalExpectedSavings: 0,
        createdAt: '2026-12-01T00:00:00Z',
        updatedAt: '2026-12-01T00:00:00Z',
      };
      const pagePayload: PaginatedShoppingPlansResponse = {
        content: [plan],
        totalElements: 1,
        totalPages: 1,
        number: 0,
        size: 10,
      };

      const getSpy = vi.spyOn(apiClient, 'get')
        .mockResolvedValueOnce({ data: pagePayload })
        .mockResolvedValueOnce({ data: plan });
      const postSpy = vi.spyOn(apiClient, 'post').mockResolvedValueOnce({ data: plan });

      const page = await apiService.getShoppingPlansPage({ page: 0, size: 10 });
      expect(getSpy).toHaveBeenNthCalledWith(1, '/shopping-plans', { params: { page: 0, size: 10 } });
      expect(page.totalElements).toBe(1);
      expect(page.content[0].id).toBe('plan-42');

      const single = await apiService.getShoppingPlan('plan-42');
      expect(getSpy).toHaveBeenNthCalledWith(2, '/shopping-plans/plan-42');
      expect(single.name).toBe('Studio Desk');

      const withItem = await apiService.addShoppingPlanItem('plan-42', {
        productId: 'prod-123',
        quantity: 2,
        targetPrice: 250,
      });
      expect(postSpy).toHaveBeenCalledWith('/shopping-plans/plan-42/items', {
        productId: 'prod-123',
        quantity: 2,
        targetPrice: 250,
      });
      expect(withItem.id).toBe('plan-42');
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

    it('renders plan list and canonical ADR-11 status filters when plans are provided', () => {
      const demoPlans = demoShoppingPlansStore.init();
      const html = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: demoPlans, initialDemoMode: false })
      );
      expect(html).toContain('Your Plans');
      expect(html).toContain('All Statuses');
      expect(html).toContain('Active');
      expect(html).toContain('Draft');
      expect(html).toContain('Paused');
      expect(html).toContain('Archived');
      expect(html).toContain('Buy Now Recommended');
      expect(html).toContain('Pending Price Drop');
    });
  });

  describe('3. Isolated Demo Sandbox Store (Memory-Only, ADR-11, ADR-17)', () => {
    it('provides isolated demo plans with canonical ADR-11 item statuses in memory only', () => {
      const plans = demoShoppingPlansStore.init();
      expect(plans.length).toBeGreaterThanOrEqual(1);

      const firstPlan = plans[0];
      expect(firstPlan.name).toBe('Studio Sound & Streaming Setup');
      expect(firstPlan.items.length).toBe(3);

      const statuses = firstPlan.items.map((it) => it.status);
      expect(statuses).toContain('BUY_NOW_RECOMMENDED');
      expect(statuses).toContain('PENDING_PRICE_DROP');
      expect(statuses).toContain('PURCHASED');
    });

    it('supports isolated CRUD, purchase, recalculate, and archive in demo store without calling apiClient', () => {
      demoShoppingPlansStore.init();
      const getSpy = vi.spyOn(apiClient, 'get');
      const postSpy = vi.spyOn(apiClient, 'post');

      const created = demoShoppingPlansStore.createPlan({
        name: 'Sandbox Test Plan',
        description: 'Audio setup',
        budgetLimit: 800,
      });

      expect(created.id).toBeDefined();
      expect(created.name).toBe('Sandbox Test Plan');
      expect(created.status).toBe('DRAFT');
      expect(getSpy).not.toHaveBeenCalled();
      expect(postSpy).not.toHaveBeenCalled();

      const fetched = demoShoppingPlansStore.getPlan(created.id);
      expect(fetched.name).toBe('Sandbox Test Plan');

      const archived = demoShoppingPlansStore.archivePlan(created.id);
      expect(archived.status).toBe('ARCHIVED');
    });

    it('renders and executes Archive, Recalculate, Mark Purchased, and Remove lifecycle state transitions', () => {
      const plans = demoShoppingPlansStore.init();
      const activePlan = plans[0];
      const buyNowItem = activePlan.items.find((i) => i.status === 'BUY_NOW_RECOMMENDED');
      const pendingItem = activePlan.items.find((i) => i.status === 'PENDING_PRICE_DROP');
      expect(buyNowItem).toBeDefined();
      expect(pendingItem).toBeDefined();

      // Verify action controls render in ShoppingPlansPage
      const initialHtml = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: plans, initialDemoMode: true })
      );
      expect(initialHtml).toContain('Recalculate');
      expect(initialHtml).toContain('Archive Plan');
      expect(initialHtml).toContain('Mark Purchased');
      expect(initialHtml).toContain('Remove');

      // Recalculate updates lastRecalculatedAt
      const recalculated = demoShoppingPlansStore.recalculatePlan(activePlan.id);
      expect(recalculated.lastRecalculatedAt).toBeDefined();

      // Mark Purchased transitions BUY_NOW_RECOMMENDED -> PURCHASED
      const afterPurchase = demoShoppingPlansStore.markItemPurchased(activePlan.id, buyNowItem!.id);
      expect(afterPurchase.items.find((i) => i.id === buyNowItem!.id)?.status).toBe('PURCHASED');

      // Remove transitions item -> REMOVED
      const afterRemove = demoShoppingPlansStore.removeItem(activePlan.id, pendingItem!.id);
      expect(afterRemove.items.find((i) => i.id === pendingItem!.id)?.status).toBe('REMOVED');

      // Archive transitions plan -> ARCHIVED and hides Recalculate/Archive controls in UI
      const afterArchive = demoShoppingPlansStore.archivePlan(activePlan.id);
      expect(afterArchive.status).toBe('ARCHIVED');
      const archivedHtml = renderToString(
        React.createElement(ShoppingPlansPage, { initialPlans: [afterArchive], initialDemoMode: true })
      );
      expect(archivedHtml).toContain('ARCHIVED');
      expect(archivedHtml).not.toContain('Archive Plan');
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
      const userInrBudget = 80000;
      const normalizedUsd = convertToUsd(userInrBudget, 'INR');
      expect(normalizedUsd).toBe(1000);

      const serverPlan: ShoppingPlan = {
        id: 'plan-inr-1',
        name: 'INR Budget Test Plan',
        description: 'Electronics',
        budgetLimit: normalizedUsd,
        currency: 'USD',
        status: 'ACTIVE',
        totalEstimatedCost: 750,
        totalExpectedSavings: 50,
        createdAt: '2026-11-30T00:00:00Z',
        updatedAt: '2026-11-30T00:00:00Z',
        items: [],
      };

      const displayBudgetInr = getDisplayPrice(serverPlan.budgetLimit ?? 0, 'INR');
      expect(displayBudgetInr).toBe(80000);
      expect(formatPrice(displayBudgetInr, 'INR')).toContain('80,000');

      const displayBudgetUsd = getDisplayPrice(serverPlan.budgetLimit ?? 0, 'USD');
      expect(displayBudgetUsd).toBe(1000);
      expect(formatPrice(displayBudgetUsd, 'USD')).toBe('$1,000');
    });

    it('normalizes INR budget updates to existing plans without double conversion', () => {
      const initialBudgetUsd = 1000;
      expect(getDisplayPrice(initialBudgetUsd, 'INR')).toBe(80000);

      const updatedInrInput = 120000;
      const updatedUsd = convertToUsd(updatedInrInput, 'INR');
      expect(updatedUsd).toBe(1500);

      const displayInr = getDisplayPrice(updatedUsd, 'INR');
      expect(displayInr).toBe(120000);

      const displayUsd = getDisplayPrice(updatedUsd, 'USD');
      expect(displayUsd).toBe(1500);
    });

    it('normalizes item target and current prices to base USD and calculates spend buffer', () => {
      const targetPriceInr = 24000;
      const currentPriceInr = 26400;

      const targetPriceUsd = convertToUsd(targetPriceInr, 'INR');
      const currentPriceUsd = convertToUsd(currentPriceInr, 'INR');

      expect(targetPriceUsd).toBe(300);
      expect(currentPriceUsd).toBe(330);

      const spendUsd = currentPriceUsd;
      const maxBudgetUsd = 1000;
      const bufferUsd = maxBudgetUsd - spendUsd;

      expect(bufferUsd).toBe(670);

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

      const updatedUsd = convertToUsd(1800, 'USD');
      expect(updatedUsd).toBe(1800);
      expect(getDisplayPrice(updatedUsd, 'USD')).toBe(1800);
    });
  });
});
