import axios from 'axios';
import type {
  Product,
  ProductWithPrices,
  Seller,
  ProductPrice,
  User,
  SavedProduct,
  Watchlist,
  PriceHistory,
  ProductAnalytics,
  ComparisonRequest,
  ComparisonResponse,
  RecommendationResponse,
  RecommendationCompareRequest,
  PriceAlert,
  WatchlistAlertPreference,
  UpdateWatchlistAlertPreferenceRequest,
  DashboardV2Response,
  DiscoverySearchResponse,
  SearchSuggestion,
  UserShoppingPreference,
  UpdateShoppingPreferenceRequest,
  AssistantConversationDTO,
  AssistantResponseDTO,
  AlternativeResponse,
  AlternativeParams,
  AlternativeQueryParams,
  PredictiveIntelligenceResponse,
  ShoppingPlan,
  PaginatedShoppingPlansResponse,
  CreateShoppingPlanDTO,
  UpdateShoppingPlanDTO,
  CreateShoppingPlanItemDTO
} from '../types';
import type { NormalizedOfferDTO } from '../marketplace';
import { convertToUsd, getDisplayPrice, getSavedCurrency, formatPrice } from '../currency';
import { getDemoPredictiveIntelligence } from '../fixtures/predictiveFixtures';

export const getApiBaseUrl = (customEnv?: { VITE_API_URL?: string; VITE_API_BASE_URL?: string }): string => {
  const envUrl = customEnv?.VITE_API_URL ?? 
                 customEnv?.VITE_API_BASE_URL ?? 
                 import.meta.env.VITE_API_URL ?? 
                 import.meta.env.VITE_API_BASE_URL;
  if (!envUrl) {
    return 'http://localhost:8080/api/v1';
  }
  const trimmed = envUrl.replace(/\/+$/, '');
  return trimmed.endsWith('/api/v1') ? trimmed : `${trimmed}/api/v1`;
};

const API_BASE_URL = getApiBaseUrl();

export const apiClient = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    'Content-Type': 'application/json',
  },
});

// Automatically inject JWT token into header and track request start timestamp
apiClient.interceptors.request.use(
  (config) => {
    (config as unknown as Record<string, unknown>).metadata = { startTime: performance.now() };
    const token = localStorage.getItem('token');
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error) => Promise.reject(error)
);

// Response interceptor for API latency logging in development
apiClient.interceptors.response.use(
  (response) => {
    const configWithMeta = response.config as unknown as { metadata?: { startTime: number } };
    if (import.meta.env.DEV && response.config && configWithMeta.metadata) {
      const duration = performance.now() - configWithMeta.metadata.startTime;
      console.debug(
        `[API Latency] ${response.config.method?.toUpperCase()} ${response.config.url} - ${duration.toFixed(2)}ms (${response.status})`
      );
    }
    return response;
  },
  (error) => {
    const configWithMeta = error.config as unknown as { metadata?: { startTime: number } };
    if (import.meta.env.DEV && error.config && configWithMeta.metadata) {
      const duration = performance.now() - configWithMeta.metadata.startTime;
      console.debug(
        `[API Latency Error] ${error.config.method?.toUpperCase()} ${error.config.url} - ${duration.toFixed(2)}ms (${error.response?.status || 'NETWORK_ERROR'})`
      );
    }
    return Promise.reject(error);
  }
);



export const apiService = {
  // Check backend health
  async checkHealth(): Promise<{ status: string; [key: string]: unknown }> {
    const response = await apiClient.get('/health');
    return response.data;
  },

  // Get list of products with pagination, sorting, and optional search (Real API)
  async getProducts(
    page: number,
    size: number,
    sortKey?: string,
    sortDir?: 'asc' | 'desc',
    search?: string
  ): Promise<{
    content: Product[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const params: Record<string, unknown> = { page, size };
    if (sortKey) {
      params.sort = `${sortKey},${sortDir || 'asc'}`;
    }
    if (search) {
      params.search = search;
    }
    const response = await apiClient.get('/products', { params });
    return response.data;
  },

  // Search products (hybrid)
  async searchProducts(query: string): Promise<ProductWithPrices[]> {
    const response = await this.getProducts(0, 50, undefined, undefined, query);
    return response.content.map(p => ({
      ...p,
      prices: [],
    }));
  },

  // Search products with multi-faceted filtering, sorting, and pagination (Real API)
  async searchProductsWithFilters(params: {
    keyword?: string;
    q?: string;
    category?: string;
    brand?: string;
    minPrice?: number;
    maxPrice?: number;
    minDiscount?: number;
    inStock?: boolean;
    dealQuality?: string;
    page?: number;
    size?: number;
    sort?: string;
  }): Promise<{
    content: ProductWithPrices[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const response = await apiClient.get('/search', { params });
    return response.data;
  },

  // Intelligent Discovery Search with structured evidence and facets (Real API)
  async discoverProducts(params: {
    query?: string;
    category?: string;
    brand?: string;
    minPrice?: number;
    maxPrice?: number;
    minRating?: number;
    minDiscount?: number;
    inStock?: boolean;
    dealQuality?: string;
    sellerId?: string;
    sort?: string;
    page?: number;
    size?: number;
    personalized?: boolean;
    hybrid?: boolean;
    naturalLanguage?: boolean;
  }): Promise<DiscoverySearchResponse> {
    const response = await apiClient.get<DiscoverySearchResponse>('/discovery/products', { params });
    return response.data;
  },

  // Dedicated Personalized Product Discovery (Phase 6.6)
  async discoverPersonalizedProducts(params: {
    query?: string;
    category?: string;
    brand?: string;
    minPrice?: number;
    maxPrice?: number;
    minRating?: number;
    minDiscount?: number;
    inStock?: boolean;
    dealQuality?: string;
    sellerId?: string;
    sort?: string;
    page?: number;
    size?: number;
  }): Promise<DiscoverySearchResponse> {
    const response = await apiClient.get<DiscoverySearchResponse>('/discovery/personalized', { params });
    return response.data;
  },


  // Search autocomplete suggestions (Real API)
  async getSearchSuggestions(query: string, limit: number = 6): Promise<SearchSuggestion[]> {
    if (!query || !query.trim()) return [];
    const response = await apiClient.get<SearchSuggestion[]>('/discovery/suggestions', {
      params: { query, limit }
    });
    return response.data;
  },

  // Get single product details (Real API)
  async getProduct(id: string): Promise<ProductWithPrices | null> {
    const response = await apiClient.get(`/products/${id}`);
    return response.data;
  },

  // Get aggregated marketplace offers for a product (Real API)
  async getProductOffers(id: string): Promise<NormalizedOfferDTO[]> {
    const response = await apiClient.get<NormalizedOfferDTO[]>(`/products/${id}/offers`);
    return response.data;
  },

  // Product CRUD Operations (Real API)
  async createProduct(product: Omit<Product, 'id' | 'createdAt' | 'updatedAt'>): Promise<Product> {
    const response = await apiClient.post('/products', product);
    return response.data;
  },

  async updateProduct(id: string, product: Omit<Product, 'id' | 'createdAt' | 'updatedAt'>): Promise<Product> {
    const response = await apiClient.put(`/products/${id}`, product);
    return response.data;
  },

  async deleteProduct(id: string): Promise<void> {
    await apiClient.delete(`/products/${id}`);
  },

  // Seller CRUD Operations (Real API)
  async getSellers(
    page: number,
    size: number,
    sortKey?: string,
    sortDir?: 'asc' | 'desc',
    search?: string
  ): Promise<{
    content: Seller[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const params: Record<string, unknown> = { page, size };
    if (sortKey) {
      params.sort = `${sortKey},${sortDir || 'asc'}`;
    }
    if (search) {
      params.search = search;
    }
    const response = await apiClient.get('/sellers', { params });
    return response.data;
  },

  async createSeller(seller: Omit<Seller, 'id' | 'createdAt' | 'updatedAt'>): Promise<Seller> {
    const response = await apiClient.post('/sellers', seller);
    return response.data;
  },

  async updateSeller(id: string, seller: Omit<Seller, 'id' | 'createdAt' | 'updatedAt'>): Promise<Seller> {
    const response = await apiClient.put(`/sellers/${id}`, seller);
    return response.data;
  },

  async deleteSeller(id: string): Promise<void> {
    await apiClient.delete(`/sellers/${id}`);
  },

  // ProductPrice CRUD Operations (Real API)
  async getProductPrices(
    page: number,
    size: number,
    sortKey?: string,
    sortDir?: 'asc' | 'desc',
    search?: string
  ): Promise<{
    content: ProductPrice[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const params: Record<string, unknown> = { page, size };
    if (sortKey) {
      params.sort = `${sortKey},${sortDir || 'asc'}`;
    }
    if (search) {
      params.search = search;
    }
    const response = await apiClient.get('/prices', { params });
    return response.data;
  },

  async createProductPrice(price: {
    productId: string;
    sellerId: string;
    currentPrice: number;
    originalPrice: number;
    productUrl?: string;
  }): Promise<ProductPrice> {
    const response = await apiClient.post('/prices', price);
    return response.data;
  },

  async updateProductPrice(
    id: string,
    price: {
      productId: string;
      sellerId: string;
      currentPrice: number;
      originalPrice: number;
      productUrl?: string;
    }
  ): Promise<ProductPrice> {
    const response = await apiClient.put(`/prices/${id}`, price);
    return response.data;
  },

  async deleteProductPrice(id: string): Promise<void> {
    await apiClient.delete(`/prices/${id}`);
  },

  async login(credentials: Record<string, unknown>): Promise<{ token: string; user: User }> {
    const response = await apiClient.post('/auth/login', credentials);
    return response.data;
  },

  async register(userData: Record<string, unknown>): Promise<{ token: string; user: User }> {
    const response = await apiClient.post('/auth/register', userData);
    return response.data;
  },
  
  async getCurrentUser(): Promise<User> {
    const response = await apiClient.get('/users/me');
    return response.data;
  },

  // Saved Products Operations (Real API)
  async getSavedProducts(): Promise<SavedProduct[]> {
    const response = await apiClient.get('/users/saved-products');
    return response.data;
  },

  async saveProduct(productId: string): Promise<void> {
    await apiClient.post(`/users/saved-products/${productId}`);
  },

  async removeProduct(productId: string): Promise<void> {
    await apiClient.delete(`/users/saved-products/${productId}`);
  },

  // Watchlist Operations (Real API with fallback)
  async getWatchlists(): Promise<Watchlist[]> {
    const response = await apiClient.get('/watchlists');
    const userCurrency = getSavedCurrency();
    return response.data.map((item: Watchlist) => {
      const targetPrice = getDisplayPrice(item.targetPrice, userCurrency);
      const currentBestPrice = getDisplayPrice(item.currentBestPrice, userCurrency);
      return {
        ...item,
        targetPrice,
        currentBestPrice,
        priceDifference: currentBestPrice - targetPrice
      };
    });
  },

  async createWatchlist(productId: string, targetPrice: number): Promise<Watchlist> {
    const userCurrency = getSavedCurrency();
    const targetPriceInUsd = convertToUsd(targetPrice, userCurrency);
    try {
      const response = await apiClient.post('/watchlists', { productId, targetPrice: targetPriceInUsd });
      const item = response.data;
      const localTargetPrice = getDisplayPrice(item.targetPrice, userCurrency);
      const localBestPrice = getDisplayPrice(item.currentBestPrice, userCurrency);
      return {
        ...item,
        targetPrice: localTargetPrice,
        currentBestPrice: localBestPrice,
        priceDifference: localBestPrice - localTargetPrice
      };
    } catch (error: unknown) {
      const err = error as { response?: { status?: number; data?: { message?: string; details?: { currentBestPrice?: number } } } };
      if (err.response && err.response.status === 409) {
        throw new Error('You are already watching this product', { cause: error });
      }
      if (err.response && err.response.status === 400) {
        const data = err.response.data;
        const details = data?.details;
        if (details && typeof details.currentBestPrice === 'number') {
          const usdPrice = details.currentBestPrice;
          const localPrice = getDisplayPrice(usdPrice, userCurrency);
          const formattedLocalPrice = formatPrice(localPrice, userCurrency);
          throw new Error(`${data.message || 'Target price must be less than the current best price.'} (${formattedLocalPrice})`, { cause: error });
        }
        throw new Error(data?.message || 'Invalid target price', { cause: error });
      }
      throw error;
    }
  },

  async updateWatchlist(id: string, targetPrice: number, active?: boolean): Promise<Watchlist> {
    const userCurrency = getSavedCurrency();
    const targetPriceInUsd = convertToUsd(targetPrice, userCurrency);
    try {
      const response = await apiClient.put(`/watchlists/${id}`, { targetPrice: targetPriceInUsd, active });
      const item = response.data;
      const localTargetPrice = getDisplayPrice(item.targetPrice, userCurrency);
      const localBestPrice = getDisplayPrice(item.currentBestPrice, userCurrency);
      return {
        ...item,
        targetPrice: localTargetPrice,
        currentBestPrice: localBestPrice,
        priceDifference: localBestPrice - localTargetPrice
      };
    } catch (error: unknown) {
      const err = error as { response?: { status?: number; data?: { message?: string; details?: { currentBestPrice?: number } } } };
      if (err.response && err.response.status === 400) {
        const data = err.response.data;
        const details = data?.details;
        if (details && typeof details.currentBestPrice === 'number') {
          const usdPrice = details.currentBestPrice;
          const localPrice = getDisplayPrice(usdPrice, userCurrency);
          const formattedLocalPrice = formatPrice(localPrice, userCurrency);
          throw new Error(`${data.message || 'Target price must be less than the current best price.'} (${formattedLocalPrice})`, { cause: error });
        }
        throw new Error(data?.message || 'Invalid target price', { cause: error });
      }
      throw error;
    }
  },

  async deleteWatchlist(id: string): Promise<void> {
    await apiClient.delete(`/watchlists/${id}`);
  },

  // Get price history for a product
  async getProductPriceHistory(
    productId: string,
    page: number,
    size: number
  ): Promise<{
    content: PriceHistory[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const response = await apiClient.get(`/products/${productId}/price-history`, {
      params: { page, size, sort: 'changedAt,desc' }
    });
    return response.data;
  },

  // Analytics and Trending Endpoints
  async getTrendingProducts(limit: number = 10): Promise<ProductWithPrices[]> {
    const response = await apiClient.get('/products/trending', { params: { limit } });
    return response.data;
  },

  async getBiggestDrops(limit: number = 10): Promise<ProductWithPrices[]> {
    const response = await apiClient.get('/products/biggest-drops', { params: { limit } });
    return response.data;
  },

  async getMostWatchedProducts(limit: number = 10): Promise<ProductWithPrices[]> {
    const response = await apiClient.get('/products/most-watched', { params: { limit } });
    return response.data;
  },

  async getMostSavedProducts(limit: number = 10): Promise<ProductWithPrices[]> {
    const response = await apiClient.get('/products/most-saved', { params: { limit } });
    return response.data;
  },

  async getProductAnalytics(productId: string): Promise<ProductAnalytics> {
    const response = await apiClient.get(`/analytics/products/${productId}`);
    return response.data;
  },

  // Get my events (User Interaction Events)
  async getMyEvents(
    page: number,
    size: number
  ): Promise<{
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    content: any[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
    last: boolean;
  }> {
    const response = await apiClient.get('/events/me', {
      params: { page, size, sort: 'createdAt,desc' }
    });
    return response.data;
  },

  // Track seller click event
  async trackSellerClick(priceId: string): Promise<void> {
    await apiClient.post(`/events/seller-click/${priceId}`);
  },

  // Get recommendations (Real API)
  async getRecommendations(params?: {
    category?: string;
    brand?: string;
    minPrice?: number;
    maxPrice?: number;
    sort?: string;
    page?: number;
    size?: number;
  }): Promise<{
    content: ProductWithPrices[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const response = await apiClient.get('/recommendations', { params });
    return response.data;
  },

  // Get similar products (Real API)
  async getSimilarProducts(productId: string, limit: number = 10): Promise<ProductWithPrices[]> {
    const response = await apiClient.get(`/recommendations/similar/${productId}`, { params: { limit } });
    return response.data;
  },

  // Get dashboard data (Real API)
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  async getDashboard(): Promise<any> {
    const response = await apiClient.get('/dashboard');
    const userCurrency = getSavedCurrency();
    const convertWatchlist = (item: Watchlist) => {
      const targetPrice = getDisplayPrice(item.targetPrice, userCurrency);
      const currentBestPrice = getDisplayPrice(item.currentBestPrice, userCurrency);
      return {
        ...item,
        targetPrice,
        currentBestPrice,
        priceDifference: currentBestPrice - targetPrice
      };
    };
    
    const data = response.data;
    if (data.priceDropAlerts) {
      data.priceDropAlerts = data.priceDropAlerts.map(convertWatchlist);
    }
    if (data.watchlists) {
      data.watchlists = data.watchlists.map(convertWatchlist);
    }
    return data;
  },

  // Assistant APIs (Phase 9 Conversation & Decision Support)
  async listAssistantConversations(): Promise<AssistantConversationDTO[]> {
    const response = await apiClient.get('/assistant/conversations');
    return response.data;
  },

  async getAssistantConversation(id: string): Promise<AssistantConversationDTO> {
    const response = await apiClient.get(`/assistant/conversations/${id}`);
    return response.data;
  },

  async createAssistantConversation(title?: string): Promise<AssistantConversationDTO> {
    const response = await apiClient.post('/assistant/conversations', { title: title || 'New Shopping Discussion' });
    return response.data;
  },

  async deleteAssistantConversation(id: string): Promise<void> {
    await apiClient.delete(`/assistant/conversations/${id}`);
  },

  async sendAssistantMessage(conversationId: string, content: string, activeProductId?: string): Promise<AssistantResponseDTO> {
    const response = await apiClient.post(`/assistant/conversations/${conversationId}/messages`, {
      content,
      activeProductId,
    });
    return response.data;
  },

  // Legacy Assistant APIs
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  async assistantChat(message: string, conversationId?: string): Promise<any> {
    const response = await apiClient.post('/assistant/chat', { message, conversationId });
    return response.data;
  },

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  async assistantCompare(productIds: string[], conversationId?: string): Promise<any> {
    const response = await apiClient.post('/assistant/compare', { productIds, conversationId });
    return response.data;
  },

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  async assistantAsk(question: string, conversationId?: string): Promise<any> {
    const response = await apiClient.post('/assistant/ask', { question, conversationId });
    return response.data;
  },

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  async assistantClearMemory(conversationId: string): Promise<any> {
    const response = await apiClient.post('/assistant/clear_memory', { conversationId });
    return response.data;
  },

  // Shopping Intelligence Module APIs (v1.1)
  async getComparison(productIds: string[], sessionId?: string): Promise<ComparisonResponse> {
    const params: Record<string, string> = {};
    if (productIds && productIds.length > 0) {
      params.ids = productIds.join(',');
    }
    if (sessionId) {
      params.sessionId = sessionId;
    }
    const response = await apiClient.get('/compare', { params });
    return response.data;
  },

  async postComparison(request: ComparisonRequest): Promise<ComparisonResponse> {
    const response = await apiClient.post('/compare', request);
    return response.data;
  },

  async saveComparison(request: ComparisonRequest): Promise<import('../types').SavedComparison> {
    const response = await apiClient.post('/compare/save', request);
    return response.data;
  },

  async getSavedComparisons(
    page: number = 0,
    size: number = 10,
    sortKey?: string,
    sortDir?: 'asc' | 'desc',
    search?: string
  ): Promise<{
    content: import('../types').SavedComparison[];
    totalPages: number;
    totalElements: number;
  }> {
    const params: Record<string, unknown> = { page, size };
    if (sortKey) params.sortKey = sortKey;
    if (sortDir) params.sortDir = sortDir;
    if (search) params.search = search;
    const response = await apiClient.get('/compare/saved', { params });
    return response.data;
  },

  async getComparisonSession(sessionId: string): Promise<ComparisonResponse> {
    const response = await apiClient.get(`/compare/${sessionId}`);
    return response.data;
  },

  async deleteSavedComparison(sessionId: string): Promise<void> {
    await apiClient.delete(`/compare/${sessionId}`);
  },

  async getIntelligenceRecommendations(productId: string, limit: number = 10, type?: string): Promise<RecommendationResponse> {
    const params: Record<string, string | number> = { limit };
    if (type) params.type = type;
    const response = await apiClient.get(`/recommendations/${productId}`, { params });
    return response.data;
  },

  async compareAndRecommend(request: RecommendationCompareRequest): Promise<RecommendationResponse> {
    const response = await apiClient.post('/recommendations/compare', request);
    return response.data;
  },

  async getIntelligenceAnalytics(productId: string): Promise<ProductAnalytics> {
    const response = await apiClient.get(`/analytics/${productId}`);
    return response.data;
  },

  // Phase 5: Smart Watchlists & Price Alerts API
  async getAlerts(page: number = 0, size: number = 20): Promise<{
    content: PriceAlert[];
    totalPages: number;
    totalElements: number;
    size: number;
    number: number;
  }> {
    const response = await apiClient.get('/alerts', { params: { page, size } });
    return response.data;
  },

  async getUnreadAlerts(): Promise<PriceAlert[]> {
    const response = await apiClient.get('/alerts/unread');
    return response.data;
  },

  async getUnreadAlertCount(): Promise<number> {
    const response = await apiClient.get('/alerts/unread/count');
    return response.data.unreadCount ?? 0;
  },

  async markAlertRead(alertId: string): Promise<PriceAlert> {
    const response = await apiClient.patch(`/alerts/${alertId}/read`);
    return response.data;
  },

  async markAllAlertsRead(): Promise<number> {
    const response = await apiClient.patch('/alerts/read-all');
    return response.data.markedCount ?? 0;
  },

  async getWatchlistAlertPreferences(watchlistId: string): Promise<WatchlistAlertPreference> {
    const response = await apiClient.get(`/watchlists/${watchlistId}/alerts`);
    return response.data;
  },

  async updateWatchlistAlertPreferences(
    watchlistId: string,
    data: UpdateWatchlistAlertPreferenceRequest
  ): Promise<WatchlistAlertPreference> {
    const response = await apiClient.put(`/watchlists/${watchlistId}/alerts`, data);
    return response.data;
  },

  async getDashboardV2(): Promise<DashboardV2Response> {
    const response = await apiClient.get('/dashboard/v2');
    return response.data;
  },

  // Phase 8: User Shopping Preferences & Personalized Intelligence
  async getUserPreferences(): Promise<UserShoppingPreference> {
    const response = await apiClient.get('/users/preferences');
    return response.data;
  },

  async updateUserPreferences(data: UpdateShoppingPreferenceRequest): Promise<UserShoppingPreference> {
    const response = await apiClient.put('/users/preferences', data);
    return response.data;
  },

  async resetUserPreferences(): Promise<void> {
    await apiClient.delete('/users/preferences');
  },

  async getPersonalizedRecommendations(limit: number = 10): Promise<RecommendationResponse> {
    const response = await apiClient.get('/recommendations/personalized', { params: { limit } });
    return response.data;
  },

  // Alternative Finder APIs (v1.2)
  async getAlternatives(productId: string, params?: AlternativeParams): Promise<AlternativeResponse> {
    const response = await apiClient.get<AlternativeResponse>(`/alternatives/product/${productId}`, { params });
    return response.data;
  },

  async getPersonalizedAlternatives(productId: string, params?: Omit<AlternativeParams, 'personalized'>): Promise<AlternativeResponse> {
    const response = await apiClient.get<AlternativeResponse>(`/alternatives/product/${productId}/personalized`, { params });
    return response.data;
  },

  async getQueryAlternatives(query: string, params?: AlternativeQueryParams): Promise<AlternativeResponse> {
    const response = await apiClient.get<AlternativeResponse>('/alternatives/query', {
      params: { query, ...params }
    });
    return response.data;
  },

  async getPersonalizedQueryAlternatives(query: string, params?: Omit<AlternativeQueryParams, 'personalized'>): Promise<AlternativeResponse> {
    const response = await apiClient.get<AlternativeResponse>('/alternatives/query/personalized', {
      params: { query, ...params }
    });
    return response.data;
  },

  // ==========================================
  // WU-14: Predictive Intelligence & Trajectory API (WU-10 / ADR-04, ADR-05, ADR-08, ADR-13, ADR-17)
  // ==========================================
  async getPredictiveIntelligence(
    productId: string,
    options?: { allowDemo?: boolean; baselinePrice?: number; sellerId?: string; region?: string }
  ): Promise<PredictiveIntelligenceResponse> {
    try {
      const params: Record<string, string> = {};
      if (options?.sellerId) params.sellerId = options.sellerId;
      if (options?.region) params.region = options.region;

      const response = await apiClient.get<PredictiveIntelligenceResponse>(
        `/intelligence/predictive/${productId}`,
        Object.keys(params).length > 0 ? { params } : undefined
      );
      return {
        ...response.data,
        isSimulated: response.data.isSimulated ?? false,
      };
    } catch (err) {
      // Demo fixtures may ONLY be returned when allowed under strict production-safety policy (ADR-17)
      const isDemoAllowed = isPredictiveDemoAllowed(options?.allowDemo);
      if (isDemoAllowed) {
        console.warn(`[Predictive API] Live endpoint unavailable; returning explicit demo fixture for ${productId}`);
        return getDemoPredictiveIntelligence(productId, options?.baselinePrice);
      }
      // Production failures propagate to caller as error/unavailable states
      throw err;
    }
  },

  // ==========================================
  // WU-14: Shopping Plans Management API (WU-09 / ADR-11 Server Authority)
  // ==========================================
  async getShoppingPlansPage(params?: { page?: number; size?: number }): Promise<PaginatedShoppingPlansResponse> {
    const response = await apiClient.get<PaginatedShoppingPlansResponse>('/shopping-plans', {
      params,
    });
    return response.data;
  },

  async getShoppingPlans(params?: { page?: number; size?: number }): Promise<ShoppingPlan[]> {
    const response = await apiClient.get<PaginatedShoppingPlansResponse | ShoppingPlan[]>('/shopping-plans', {
      params,
    });
    if (Array.isArray(response.data)) {
      return response.data;
    }
    return response.data?.content ?? [];
  },

  async getShoppingPlan(id: string): Promise<ShoppingPlan> {
    const response = await apiClient.get<ShoppingPlan>(`/shopping-plans/${id}`);
    return response.data;
  },

  async createShoppingPlan(data: CreateShoppingPlanDTO): Promise<ShoppingPlan> {
    const response = await apiClient.post<ShoppingPlan>('/shopping-plans', data);
    return response.data;
  },

  async updateShoppingPlan(id: string, data: UpdateShoppingPlanDTO): Promise<ShoppingPlan> {
    const response = await apiClient.patch<ShoppingPlan>(`/shopping-plans/${id}`, data);
    return response.data;
  },

  async archiveShoppingPlan(id: string): Promise<ShoppingPlan> {
    const response = await apiClient.patch<ShoppingPlan>(`/shopping-plans/${id}`, {
      status: 'ARCHIVED',
    });
    return response.data;
  },

  async addShoppingPlanItem(planId: string, item: CreateShoppingPlanItemDTO): Promise<ShoppingPlan> {
    const response = await apiClient.post<ShoppingPlan>(`/shopping-plans/${planId}/items`, item);
    return response.data;
  },

  async markShoppingPlanItemPurchased(planId: string, itemId: string): Promise<ShoppingPlan> {
    const response = await apiClient.post<ShoppingPlan>(`/shopping-plans/${planId}/items/${itemId}/purchase`);
    return response.data;
  },

  async removeShoppingPlanItem(planId: string, itemId: string): Promise<ShoppingPlan> {
    const response = await apiClient.delete<ShoppingPlan>(`/shopping-plans/${planId}/items/${itemId}`);
    return response.data;
  },

  async recalculateShoppingPlan(id: string): Promise<ShoppingPlan> {
    const response = await apiClient.post<ShoppingPlan>(`/shopping-plans/${id}/recalculate`);
    return response.data;
  }
};

/**
 * Evaluates whether demonstration mock data is permitted under the strict production-safety policy (ADR-17).
 * Both an explicit development/demo-build environment condition AND a caller/user opt-in are required.
 * Query flags (?demo=true, ?simulate=true) and options.allowDemo MUST NOT activate mock data in a production build.
 */
export function isPredictiveDemoAllowed(allowDemoOption?: boolean): boolean {
  const env = typeof import.meta !== 'undefined' ? import.meta.env : undefined;

  // 1. Strict environment condition: Must be development mode or an explicit demo build.
  // In production (PROD === true or MODE === 'production'), mock activation is strictly blocked
  // unless VITE_ENABLE_DEMO_FIXTURES is explicitly 'true'.
  const isProduction = env?.PROD === true || env?.MODE === 'production';
  const isDemoBuild = env?.VITE_ENABLE_DEMO_FIXTURES === 'true';

  if (isProduction && !isDemoBuild) {
    return false;
  }

  // 2. Caller or user opt-in required (via options.allowDemo or explicit URL parameter)
  const isOptedIn = Boolean(allowDemoOption) || isExplicitDemoRequested();
  return isOptedIn;
}

/**
 * Checks if the user or environment explicitly requested demonstration mode via query parameter.
 * NOTE: Per ADR-17, this cannot activate demo mode independently in production without isPredictiveDemoAllowed().
 */
export function isExplicitDemoRequested(): boolean {
  try {
    if (typeof window !== 'undefined' && window.location) {
      const searchParams = new URLSearchParams(window.location.search);
      return searchParams.get('demo') === 'true' || searchParams.get('simulate') === 'true';
    }
  } catch {
    // Ignore in non-browser or SSR contexts
  }
  return false;
}

// ==========================================
// Explicit Demo-Only Shopping Plans Store (ADR-11, ADR-17)
// Retained strictly for sandbox/testing; genuinely memory-only (ZERO localStorage persistence).
// Must be explicitly initialized via init(); never initializes implicitly.
// ==========================================
let inMemoryPlans: ShoppingPlan[] | null = null;

export const demoShoppingPlansStore = {
  init: (): ShoppingPlan[] => {
    inMemoryPlans = getDefaultShoppingPlans();
    return inMemoryPlans;
  },
  getPlans: (): ShoppingPlan[] => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return inMemoryPlans;
  },
  getPlan: (id: string): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    const p = inMemoryPlans.find(x => x.id === id);
    if (!p) throw new Error(`Demo shopping plan ${id} not found`);
    return p;
  },
  createPlan: (data: CreateShoppingPlanDTO): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return saveLocalShoppingPlan(data);
  },
  updatePlan: (id: string, data: UpdateShoppingPlanDTO): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return updateLocalShoppingPlan(id, data);
  },
  archivePlan: (id: string): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return updateLocalShoppingPlan(id, { status: 'ARCHIVED' });
  },
  addItem: (planId: string, item: CreateShoppingPlanItemDTO): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return addLocalShoppingPlanItem(planId, item);
  },
  markItemPurchased: (planId: string, itemId: string): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return markLocalShoppingPlanItemPurchased(planId, itemId);
  },
  removeItem: (planId: string, itemId: string): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return removeLocalShoppingPlanItem(planId, itemId);
  },
  recalculatePlan: (id: string): ShoppingPlan => {
    if (!inMemoryPlans) {
      throw new Error('Demo shopping plans store has not been initialized');
    }
    return recalculateLocalShoppingPlan(id);
  },
  reset: (): void => {
    inMemoryPlans = null;
  }
};

function getDefaultShoppingPlans(): ShoppingPlan[] {
  return [
    {
      id: 'plan-audio-creator',
      name: 'Studio Sound & Streaming Setup',
      description: 'Audio gear shortlist for creator desk.',
      budgetLimit: 1200,
      currency: 'USD',
      status: 'ACTIVE',
      totalEstimatedCost: 887.99,
      totalExpectedSavings: 110.00,
      lastRecalculatedAt: '2026-11-30T12:00:00Z',
      createdAt: '2026-11-20T10:00:00Z',
      updatedAt: '2026-11-30T12:00:00Z',
      items: [
        {
          id: 'item-headphones',
          planId: 'plan-audio-creator',
          productId: 'prod-sony-wh1000xm5',
          productName: 'Sony WH-1000XM5 Wireless Headphones',
          status: 'BUY_NOW_RECOMMENDED',
          quantity: 1,
          targetPrice: 320,
          snapshotCurrentPrice: 329.00,
          snapshotPredictedPrice: 332.00,
          expectedSavings: 0,
          dropProbability: 0.18,
          timingSignal: 'BUY_NOW',
          probabilityCalibrationStatus: 'CALIBRATED',
          forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
          currency: 'USD',
          createdAt: '2026-11-20T10:05:00Z',
          updatedAt: '2026-11-30T12:00:00Z',
        },
        {
          id: 'item-mic',
          planId: 'plan-audio-creator',
          productId: 'prod-shure-sm7b',
          productName: 'Shure SM7B Cardioid Dynamic Microphone',
          status: 'PENDING_PRICE_DROP',
          quantity: 1,
          targetPrice: 350,
          snapshotCurrentPrice: 399.00,
          snapshotPredictedPrice: 359.00,
          expectedSavings: 40.00,
          dropProbability: 0.64,
          timingSignal: 'WAIT',
          probabilityCalibrationStatus: 'CALIBRATED',
          forecastEligibility: 'CONTINUOUS_CURVE_ELIGIBLE',
          currency: 'USD',
          createdAt: '2026-11-20T10:10:00Z',
          updatedAt: '2026-11-28T09:00:00Z',
        },
        {
          id: 'item-interface',
          planId: 'plan-audio-creator',
          productId: 'prod-focusrite-2i2',
          productName: 'Focusrite Scarlett 2i2 4th Gen',
          status: 'PURCHASED',
          quantity: 1,
          targetPrice: 160,
          snapshotCurrentPrice: 159.99,
          expectedSavings: 70.00,
          currency: 'USD',
          purchasedAt: '2026-11-25T15:30:00Z',
          createdAt: '2026-11-20T10:15:00Z',
          updatedAt: '2026-11-25T15:30:00Z',
        },
      ],
    },
    {
      id: 'plan-home-office',
      name: 'Ergonomic Workspace 2026',
      description: 'Long-term office seating plan.',
      budgetLimit: 1500,
      currency: 'USD',
      status: 'DRAFT',
      totalEstimatedCost: 950.00,
      totalExpectedSavings: null,
      createdAt: '2026-11-28T14:00:00Z',
      updatedAt: '2026-11-30T16:00:00Z',
      items: [
        {
          id: 'item-chair',
          planId: 'plan-home-office',
          productId: 'prod-herman-embody',
          productName: 'Herman Miller Embody Ergonomic Chair',
          status: 'PENDING_PRICE_DROP',
          quantity: 1,
          targetPrice: 900,
          snapshotCurrentPrice: 950.00,
          currency: 'USD',
          createdAt: '2026-11-28T14:15:00Z',
          updatedAt: '2026-11-28T14:15:00Z',
        },
      ],
    },
  ];
}

function getLocalShoppingPlans(): ShoppingPlan[] {
  if (!inMemoryPlans) {
    throw new Error('Demo shopping plans store has not been initialized');
  }
  return inMemoryPlans;
}

function saveLocalShoppingPlans(plans: ShoppingPlan[]): void {
  if (!inMemoryPlans) {
    throw new Error('Demo shopping plans store has not been initialized');
  }
  inMemoryPlans = plans;
}

function recomputeDemoPlanAggregates(plan: ShoppingPlan): void {
  const activeOrPurchased = plan.items.filter((it) => it.status !== 'REMOVED');
  plan.totalEstimatedCost = Number(
    activeOrPurchased
      .reduce((acc, it) => acc + (it.snapshotCurrentPrice ?? it.targetPrice ?? 0) * (it.quantity || 1), 0)
      .toFixed(2)
  );
  const withSavings = activeOrPurchased.filter((it) => it.expectedSavings !== undefined && it.expectedSavings !== null);
  plan.totalExpectedSavings =
    withSavings.length > 0
      ? Number(withSavings.reduce((acc, it) => acc + (it.expectedSavings ?? 0) * (it.quantity || 1), 0).toFixed(2))
      : null;
}

function resolveDemoTerminalStatus(plan: ShoppingPlan): void {
  if (plan.items.length === 0) return;
  const allTerminal = plan.items.every((it) => it.status === 'PURCHASED' || it.status === 'REMOVED');
  if (!allTerminal) return;
  const anyPurchased = plan.items.some((it) => it.status === 'PURCHASED');
  plan.status = anyPurchased ? 'COMPLETED' : 'ARCHIVED';
}

function saveLocalShoppingPlan(data: CreateShoppingPlanDTO): ShoppingPlan {
  const plans = getLocalShoppingPlans();
  const id = `plan-${Date.now()}`;
  const now = new Date().toISOString();
  const newPlan: ShoppingPlan = {
    id,
    name: data.name,
    description: data.description ?? null,
    budgetLimit: data.budgetLimit ?? null,
    currency: 'USD',
    status: 'DRAFT',
    items: [],
    totalEstimatedCost: 0,
    totalExpectedSavings: null,
    createdAt: now,
    updatedAt: now,
  };
  plans.unshift(newPlan);
  saveLocalShoppingPlans(plans);
  return newPlan;
}

function updateLocalShoppingPlan(id: string, data: UpdateShoppingPlanDTO): ShoppingPlan {
  const plans = getLocalShoppingPlans();
  const index = plans.findIndex(p => p.id === id);
  if (index === -1) throw new Error(`Shopping plan ${id} not found`);
  const now = new Date().toISOString();
  const updated: ShoppingPlan = {
    ...plans[index],
    ...(data.name !== undefined ? { name: data.name } : {}),
    ...(data.description !== undefined ? { description: data.description } : {}),
    ...(data.budgetLimit !== undefined ? { budgetLimit: data.budgetLimit } : {}),
    ...(data.status !== undefined ? { status: data.status } : {}),
    updatedAt: now,
  };
  plans[index] = updated;
  saveLocalShoppingPlans(plans);
  return updated;
}

function addLocalShoppingPlanItem(planId: string, item: CreateShoppingPlanItemDTO): ShoppingPlan {
  const plans = getLocalShoppingPlans();
  const plan = plans.find(p => p.id === planId);
  if (!plan) throw new Error(`Shopping plan ${planId} not found`);
  const now = new Date().toISOString();
  plan.items.push({
    id: `item-${Date.now()}`,
    planId,
    productId: item.productId,
    productName: `Product ${item.productId.slice(0, 8)}`,
    status: 'PENDING_PRICE_DROP',
    quantity: item.quantity ?? 1,
    targetPrice: item.targetPrice ?? null,
    currency: 'USD',
    createdAt: now,
    updatedAt: now,
  });
  recomputeDemoPlanAggregates(plan);
  plan.updatedAt = now;
  saveLocalShoppingPlans(plans);
  return { ...plan, items: [...plan.items] };
}

function markLocalShoppingPlanItemPurchased(planId: string, itemId: string): ShoppingPlan {
  const plans = getLocalShoppingPlans();
  const plan = plans.find(p => p.id === planId);
  if (!plan) throw new Error(`Shopping plan ${planId} not found`);
  const item = plan.items.find(i => i.id === itemId);
  if (!item) throw new Error(`Item ${itemId} not found in plan ${planId}`);
  const now = new Date().toISOString();
  item.status = 'PURCHASED';
  item.purchasedAt = now;
  item.updatedAt = now;
  resolveDemoTerminalStatus(plan);
  recomputeDemoPlanAggregates(plan);
  plan.updatedAt = now;
  saveLocalShoppingPlans(plans);
  return { ...plan, items: [...plan.items] };
}

function removeLocalShoppingPlanItem(planId: string, itemId: string): ShoppingPlan {
  const plans = getLocalShoppingPlans();
  const plan = plans.find(p => p.id === planId);
  if (!plan) throw new Error(`Shopping plan ${planId} not found`);
  const item = plan.items.find(i => i.id === itemId);
  if (!item) throw new Error(`Item ${itemId} not found in plan ${planId}`);
  const now = new Date().toISOString();
  item.status = 'REMOVED';
  item.removedAt = now;
  item.updatedAt = now;
  resolveDemoTerminalStatus(plan);
  recomputeDemoPlanAggregates(plan);
  plan.updatedAt = now;
  saveLocalShoppingPlans(plans);
  return { ...plan, items: [...plan.items] };
}

function recalculateLocalShoppingPlan(id: string): ShoppingPlan {
  const plans = getLocalShoppingPlans();
  const plan = plans.find(p => p.id === id);
  if (!plan) throw new Error(`Shopping plan ${id} not found`);
  const now = new Date().toISOString();
  recomputeDemoPlanAggregates(plan);
  plan.lastRecalculatedAt = now;
  plan.updatedAt = now;
  saveLocalShoppingPlans(plans);
  return { ...plan, items: [...plan.items] };
}


