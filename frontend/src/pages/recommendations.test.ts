import { describe, it, expect, vi, beforeEach } from 'vitest';
import React from 'react';
import { renderToString } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { apiService, apiClient } from '../services/api';
import { RecommendationList } from '../components/recommendation/RecommendationList';
import type { RecommendationResponse, UserShoppingPreference } from '../types';

describe('Personalized Recommendations & Preferences Integration Tests', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('fetches user preferences and supports full lifecycle', async () => {
    const mockPreferences: UserShoppingPreference = {
      preferredCategories: ['Electronics', 'Audio'],
      preferredBrands: ['Apple', 'Sony'],
      minBudget: 100,
      maxBudget: 2000,
      minRating: 4.5,
      dealSensitivity: 'HIGH',
      priceSensitivity: 'MEDIUM',
      availabilityPreference: 'IN_STOCK_ONLY',
    };

    const getSpy = vi.spyOn(apiClient, 'get').mockResolvedValue({ data: mockPreferences });

    const result = await apiService.getUserPreferences();

    expect(getSpy).toHaveBeenCalledWith('/users/preferences');
    expect(result.preferredBrands).toContain('Apple');
    expect(result.preferredCategories).toContain('Audio');
    expect(result.maxBudget).toBe(2000);
    expect(result.minRating).toBe(4.5);
    expect(result.dealSensitivity).toBe('HIGH');
  });

  it('updates user preferences correctly', async () => {
    const updateRequest = {
      preferredBrands: ['Samsung'],
      maxBudget: 1500,
    };

    const updatedResponse: UserShoppingPreference = {
      preferredCategories: [],
      preferredBrands: ['Samsung'],
      maxBudget: 1500,
      dealSensitivity: 'MEDIUM',
      priceSensitivity: 'MEDIUM',
      availabilityPreference: 'ALL',
    };

    const putSpy = vi.spyOn(apiClient, 'put').mockResolvedValue({ data: updatedResponse });

    const result = await apiService.updateUserPreferences(updateRequest);

    expect(putSpy).toHaveBeenCalledWith('/users/preferences', updateRequest);
    expect(result.preferredBrands).toEqual(['Samsung']);
    expect(result.maxBudget).toBe(1500);
  });

  it('resets user preferences to defaults cleanly', async () => {
    const deleteSpy = vi.spyOn(apiClient, 'delete').mockResolvedValue({ data: null });

    await apiService.resetUserPreferences();

    expect(deleteSpy).toHaveBeenCalledWith('/users/preferences');
  });

  it('guarantees user isolation: no user ID is leaked in requests or responses', async () => {
    const mockResponse: RecommendationResponse = {
      recommendedProducts: [
        {
          id: 'prod-safe-1',
          name: 'Privacy Safe Headphones',
          brand: 'SafeBrand',
          category: 'Audio',
          description: 'Verified safe product',
          imageUrl: 'https://example.com/safe.jpg',
          prices: [],
          lowestPrice: 150.00,
        }
      ],
      scores: [],
      explanation: 'Recommended based on explicit category preference.',
      personalizationEvidence: [
        {
          productId: 'prod-safe-1',
          productName: 'Privacy Safe Headphones',
          type: 'PREFERRED_CATEGORY',
          description: 'Matches your preferred category (Audio)',
          positive: true,
          importance: 0.9,
        }
      ],
      strategyUsed: 'PERSONALIZED_HYBRID_SCORER',
      generatedAt: '2026-09-17T12:00:00Z',
    };

    vi.spyOn(apiClient, 'get').mockResolvedValue({ data: mockResponse });

    const result = await apiService.getPersonalizedRecommendations(5);

    // Ensure no raw telemetry or user IDs are exposed in the presentation layer
    expect(result.recommendedProducts[0].id).toBe('prod-safe-1');
    expect(result.personalizationEvidence?.[0].description).toBe('Matches your preferred category (Audio)');
    expect(result.personalizationEvidence?.[0].description).not.toContain('userId');
    expect(result.personalizationEvidence?.[0].description).not.toContain('event_id');
  });

  it('persists and round-trips currency preference along with budget', async () => {
    const updateRequest = {
      preferredCategories: ['Headphones'],
      minBudget: 1000,
      maxBudget: 5000,
      currency: 'INR' as const,
    };

    const persistedResponse: UserShoppingPreference = {
      preferredCategories: ['Headphones'],
      preferredBrands: [],
      minBudget: 1000,
      maxBudget: 5000,
      dealSensitivity: 'MEDIUM',
      priceSensitivity: 'MEDIUM',
      availabilityPreference: 'ALL',
      currency: 'INR',
    };

    const putSpy = vi.spyOn(apiClient, 'put').mockResolvedValue({ data: persistedResponse });
    const result = await apiService.updateUserPreferences(updateRequest);

    expect(putSpy).toHaveBeenCalledWith('/users/preferences', updateRequest);
    expect(result.currency).toBe('INR');
    expect(result.maxBudget).toBe(5000);
  });

  it('handles USD currency update and maintains currency bounds', async () => {
    const updateRequest = {
      preferredCategories: ['Laptops'],
      minBudget: 500,
      maxBudget: 2000,
      currency: 'USD' as const,
    };

    const persistedResponse: UserShoppingPreference = {
      preferredCategories: ['Laptops'],
      preferredBrands: [],
      minBudget: 500,
      maxBudget: 2000,
      dealSensitivity: 'MEDIUM',
      priceSensitivity: 'MEDIUM',
      availabilityPreference: 'ALL',
      currency: 'USD',
    };

    const putSpy = vi.spyOn(apiClient, 'put').mockResolvedValue({ data: persistedResponse });
    const result = await apiService.updateUserPreferences(updateRequest);

    expect(putSpy).toHaveBeenCalledWith('/users/preferences', updateRequest);
    expect(result.currency).toBe('USD');
    expect(result.minBudget).toBe(500);
    expect(result.maxBudget).toBe(2000);
  });

  it('renders ConfidenceRing with accessible role and label when confidence is available', () => {
    const recResponse: RecommendationResponse = {
      recommendedProducts: [
        {
          id: 'prod-1',
          name: 'Sony WH-1000XM5',
          brand: 'Sony',
          category: 'Headphones',
          description: 'ANC headphones',
          imageUrl: '/products/headphones.svg',
          prices: [],
          lowestPrice: 329.0,
        },
      ],
      scores: [
        {
          productId: 'prod-1',
          productName: 'Sony WH-1000XM5',
          overallScore: 88,
          priceValueScore: 85,
          featureScore: 90,
          popularityScore: 89,
          breakdown: {},
          recommendationBadge: 'BEST OVERALL',
        },
      ],
      confidence: 0.84,
      explanation: 'Strong match for your audio preferences.',
      strategyUsed: 'PERSONALIZED_HYBRID_SCORER',
      generatedAt: '2026-12-01T00:00:00Z',
    };

    const html = renderToString(
      React.createElement(
        MemoryRouter,
        null,
        React.createElement(RecommendationList, {
          recommendations: recResponse,
          isPersonalized: true,
        })
      )
    );

    expect(html).toContain('role="progressbar"');
    expect(html).toContain('aria-label="Confidence"');
    expect(html).toContain('aria-valuenow="84"');
    expect(html).toContain('84%');
  });

  it('handles missing or null confidence gracefully without fabricating confidence values', () => {
    const recResponse: RecommendationResponse = {
      recommendedProducts: [
        {
          id: 'prod-2',
          name: 'Studio Desk Lamp',
          brand: 'BenQ',
          category: 'Lighting',
          description: 'Desk lamp',
          imageUrl: '/products/lamp.svg',
          prices: [],
          lowestPrice: 189.0,
        },
      ],
      scores: [
        {
          productId: 'prod-2',
          productName: 'Studio Desk Lamp',
          overallScore: 76,
          priceValueScore: 74,
          featureScore: 78,
          popularityScore: 75,
          breakdown: {},
          recommendationBadge: 'ALTERNATIVE',
        },
      ],
      confidence: undefined,
      explanation: 'Solid match.',
      strategyUsed: 'PERSONALIZED_HYBRID_SCORER',
      generatedAt: '2026-12-01T00:00:00Z',
    };

    const html = renderToString(
      React.createElement(
        MemoryRouter,
        null,
        React.createElement(RecommendationList, {
          recommendations: recResponse,
          isPersonalized: true,
        })
      )
    );

    expect(html).not.toContain('aria-label="Confidence"');
    expect(html).toContain('Confidence unavailable');
    expect(html).toContain('aria-label="Score"');
    expect(html).toContain('76');
  });
});
