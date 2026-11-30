export type CurrencyCode = 'USD' | 'INR' | 'EUR' | 'GBP' | 'JPY';

export interface Product {
  id: string;
  name: string;
  brand: string;
  description: string;
  category: string;
  imageUrl: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface Seller {
  id: string;
  name: string;
  websiteUrl: string;
  logoUrl: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface ProductPrice {
  id: string;
  productId?: string;
  sellerId?: string;
  currentPrice: number;
  originalPrice: number;
  discountPercentage: number;
  productUrl: string;
  lastUpdated: string;
  product?: Product;
  seller?: Seller;
  createdAt?: string;
  updatedAt?: string;
}

export interface ProductWithPrices extends Product {
  prices: ProductPrice[];
  lowestPrice?: number;
  highestPrice?: number;
  currentBestPrice?: number;
  relevanceScore?: number;
  dealQuality?: 'EXCELLENT_DEAL' | 'GOOD_DEAL' | 'FAIR_PRICE' | 'ABOVE_AVERAGE' | 'HIGH_PRICE' | 'INSUFFICIENT_DATA' | 'FAIR_DEAL' | 'OVERPRICED';
  priceTrend?: 'FALLING' | 'RISING' | 'STABLE';
  purchaseSignal?: 'BUY_NOW' | 'GOOD_TIME' | 'WAIT';
  isHistoricalLow?: boolean;
  discoveryBadges?: string[];
  discoveryReasons?: string[];
  rating?: number;
  reviewCount?: number;
  inStock?: boolean;

  // Personalization Intelligence (Phase 6.6)
  personalizedScore?: number;
  personalizationAdjustment?: number;
  personalizedEvidence?: PersonalizedAlternativeEvidence;
}

export interface InterpretedQuery {
  originalQuery: string;
  normalizedQuery: string;
  cleanSearchTerms: string;
  detectedBrand?: string;
  detectedCategory?: string;
  minPrice?: number;
  maxPrice?: number;
  rawMinPrice?: number;
  rawMaxPrice?: number;
  sourceCurrency?: CurrencyCode | string;
  minRating?: number;
  inStockOnly?: boolean;
  dealIntent?: boolean;
  interpretationNotes?: string[];
}

export interface DiscoverySearchResponse {
  content: ProductWithPrices[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  interpretedQuery?: InterpretedQuery;
  appliedSort?: string;
  executionTimeMs?: number;
  availableCategories: string[];
  availableBrands: string[];
}

export interface SearchSuggestion {
  text: string;
  type: 'PRODUCT' | 'BRAND' | 'CATEGORY';
  productId?: string;
  category?: string;
  brand?: string;
  bestPrice?: number;
}

export interface User {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  role: 'USER' | 'ADMIN';
  enabled: boolean;
}

export interface SavedProduct {
  productId: string;
  name: string;
  brand: string;
  category: string;
  imageUrl: string;
  bestPrice: number | null;
  savedAt: string;
}

export interface Watchlist {
  id: string;
  productId: string;
  productName: string;
  brand: string;
  imageUrl: string;
  targetPrice: number;
  currentBestPrice: number;
  priceDifference: number;
  active: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface PriceHistory {
  id: string;
  productId: string;
  productName: string;
  sellerId: string;
  sellerName: string;
  oldPrice: number;
  newPrice: number;
  priceDifference: number;
  changePercentage: number;
  changedAt: string;
}

export type PriceTrend = 'RISING' | 'FALLING' | 'STABLE' | 'INSUFFICIENT_DATA';
export type PriceVolatility = 'LOW' | 'MEDIUM' | 'HIGH' | 'INSUFFICIENT_DATA';
export type DealQuality = 'EXCELLENT_DEAL' | 'GOOD_DEAL' | 'FAIR_PRICE' | 'ABOVE_AVERAGE' | 'HIGH_PRICE' | 'INSUFFICIENT_DATA';
export type PurchaseSignal = 'BUY_NOW' | 'GOOD_TIME' | 'WAIT' | 'NEUTRAL' | 'INSUFFICIENT_DATA';

export interface HistoricalPricePoint {
  timestamp: string;
  price: number;
  sellerId?: string;
  sellerName?: string;
}

export interface PriceDropRecoveryEvent {
  eventType: 'MAJOR_DROP' | 'PRICE_INCREASE' | 'RECOVERY_AFTER_DROP' | 'NEW_HISTORICAL_LOW' | 'NEW_HISTORICAL_HIGH';
  percentageChange: number;
  amountChange: number;
  resultingPrice: number;
  occurredAt: string;
  description: string;
}

export interface ProductAnalytics {
  productId: string;
  viewCount: number;
  saveCount: number;
  watchlistCount: number;
  priceChangeCount: number;
  trendingScore: number;

  // Phase 4 fields
  currentPrice?: number;
  historicalMin?: number;
  historicalMax?: number;
  historicalAvg?: number;
  historicalMedian?: number;
  priceRange?: number;
  volatilityValue?: number;
  volatility?: PriceVolatility;
  trend?: PriceTrend;
  trendPercentage?: number;
  pricePositionScore?: number;
  dealQuality?: DealQuality;
  purchaseSignal?: PurchaseSignal;
  purchaseSignalReason?: string;
  supportingEvidence?: string[];
  observationCount?: number;
  historicalLowDistance?: number;
  historicalAverageDistance?: number;
  historicalEvents?: PriceDropRecoveryEvent[];
  priceSeries?: HistoricalPricePoint[];
  analyzedAt?: string;
}

export interface UserInteractionEvent {
  id: string;
  userId?: string;
  userEmail?: string;
  productId?: string;
  productName?: string;
  sellerId?: string;
  sellerName?: string;
  interactionType:
    | 'PRODUCT_VIEW'
    | 'PRODUCT_SAVE'
    | 'PRODUCT_UNSAVE'
    | 'WATCHLIST_CREATE'
    | 'WATCHLIST_DELETE'
    | 'PRICE_HISTORY_VIEW'
    | 'SELLER_CLICK'
    | 'SEARCH'
    | 'TRENDING_VIEW';
  createdAt?: string;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  metadata?: Record<string, any>;
}

export interface ComparisonRequest {
  productIds: string[];
  category?: string;
  criteria?: string[];
  userId?: string;
  sessionToken?: string;
  name?: string;
  notes?: string;
}

export interface ComparisonRow {
  featureName: string;
  category: string;
  valuesByProductId: Record<string, string>;
  isHighlight: boolean;
  highlightedProductIds?: string[];
  rowType?: string;
}

export interface ProductScore {
  productId: string;
  productName: string;
  overallScore: number;
  baseScore?: number;
  personalizationContribution?: number;
  priceValueScore: number;
  featureScore: number;
  popularityScore: number;
  breakdown: Record<string, number>;
  personalizationBreakdown?: Record<string, number>;
  recommendationBadge: string;
}

export interface ComparisonResponse {
  comparisonId: string;
  products: ProductWithPrices[];
  rows: ComparisonRow[];
  scores: Record<string, ProductScore>;
  summary: string;
  createdAt: string;
}

export interface SavedComparison {
  id: string;
  userId: string;
  sessionId?: string;
  name: string;
  productIds: string[];
  notes?: string;
  createdAt: string;
  products?: ProductWithPrices[];
}

export interface EvidenceItem {
  productId: string;
  productName: string;
  type: string;
  description: string;
  metricName?: string;
  metricValue?: number | string;
  comparisonValue?: number | string;
  positive: boolean;
  importance: number;
}

export interface RecommendationCompareRequest {
  productIds: string[];
  recommendationType?: string;
}

export interface RecommendationResponse {
  targetProductId?: string;
  userId?: string;
  recommendedProducts: ProductWithPrices[];
  recommendedProduct?: ProductWithPrices;
  recommendationType?: string;
  score?: number;
  baseScore?: number;
  personalizationContribution?: number;
  confidence?: number;
  explanation: string;
  supportingFactors?: string[];
  tradeOffs?: string[];
  evidence?: EvidenceItem[];
  personalizationEvidence?: EvidenceItem[];
  scores: ProductScore[];
  scoringStrategy?: string;
  explanationStrategy?: string;
  strategyUsed: string;
  generatedAt: string;
}

export type AlertType =
  | 'PRICE_DROP'
  | 'PRICE_TARGET_REACHED'
  | 'HISTORICAL_LOW_REACHED'
  | 'GOOD_DEAL_DETECTED'
  | 'PRICE_INCREASE'
  | 'PRICE_RECOVERY'
  | 'BACK_IN_STOCK';

export interface PriceAlert {
  id: string;
  userId: string;
  productId: string;
  productName: string;
  productImageUrl?: string;
  watchlistId?: string;
  alertType: AlertType;
  title: string;
  message: string;
  triggerValue?: number;
  observedValue?: number;
  read: boolean;
  readAt?: string;
  createdAt: string;
}

export interface WatchlistAlertPreference {
  id: string;
  watchlistId: string;
  enabled: boolean;
  priceDropEnabled: boolean;
  priceDropPercentage: number;
  targetPriceEnabled: boolean;
  historicalLowEnabled: boolean;
  goodDealEnabled: boolean;
  backInStockEnabled: boolean;
  priceIncreaseEnabled: boolean;
}

export interface UpdateWatchlistAlertPreferenceRequest {
  enabled?: boolean;
  priceDropEnabled?: boolean;
  priceDropPercentage?: number;
  targetPriceEnabled?: boolean;
  historicalLowEnabled?: boolean;
  goodDealEnabled?: boolean;
  backInStockEnabled?: boolean;
  priceIncreaseEnabled?: boolean;
}

// Phase 6: Dashboard V2 Types
export interface DashboardOverview {
  activeWatchlistsCount: number;
  unreadAlertsCount: number;
  historicalLowCount: number;
  goodOrExcellentDealCount: number;
  recentPriceDropCount: number;
  savedComparisonsCount: number;
  savedProductsCount: number;
}

export interface AttentionItem {
  productId: string;
  productName: string;
  productImageUrl?: string;
  brand?: string;
  urgencyScore: number;
  urgencyLevel: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'INFO';
  primaryReason: string;
  supportingEvidence?: string[];
  currentPrice: number;
  targetPrice?: number;
  dealQuality?: string;
  purchaseSignal?: string;
  navigationUrl: string;
}

export interface PriceOpportunity {
  productId: string;
  productName: string;
  productImageUrl?: string;
  brand?: string;
  currentPrice: number;
  historicalMin?: number;
  historicalAvg?: number;
  dealQuality?: string;
  purchaseSignal?: string;
  keyEvidence?: string;
  navigationUrl: string;
}

export interface WatchedProductCard {
  productId: string;
  watchlistId: string;
  productName: string;
  brand?: string;
  category?: string;
  imageUrl?: string;
  currentPrice: number;
  targetPrice?: number;
  historicalMin?: number;
  historicalAvg?: number;
  volatility?: string;
  trend?: string;
  trendPercentage?: number;
  dealQuality?: string;
  purchaseSignal?: string;
  targetMet: boolean;
  active: boolean;
}

export interface DashboardRecommendations {
  items: Array<{
    productId: string;
    productName: string;
    productImageUrl?: string;
    brand?: string;
    currentPrice?: number;
    recommendationType?: string;
    score?: number;
    confidence?: number;
    keyReason?: string;
    explanation?: string;
  }>;
  strategyUsed?: string;
  generatedAt?: string;
  available: boolean;
}

export interface RecentActivity {
  id: string;
  productId: string;
  productName: string;
  productImageUrl?: string;
  eventType: string;
  title: string;
  description: string;
  observedPrice?: number;
  amountChange?: number;
  percentageChange?: number;
  timestamp: string;
}

export interface DashboardV2Response {
  overview: DashboardOverview;
  attentionItems: AttentionItem[];
  priceOpportunities: PriceOpportunity[];
  watchedProducts: WatchedProductCard[];
  recentAlerts: PriceAlert[];
  recommendations: DashboardRecommendations;
  recentActivity: RecentActivity[];
  generatedAt: string;
}

// Phase 8: User Shopping Preferences & Personalized Intelligence
export type DealSensitivity = 'LOW' | 'MEDIUM' | 'HIGH';
export type PriceSensitivity = 'LOW' | 'MEDIUM' | 'HIGH';
export type AvailabilityPreference = 'ALL' | 'IN_STOCK_ONLY';

export interface UserShoppingPreference {
  id?: string;
  userId?: string;
  preferredCategories: string[];
  preferredBrands: string[];
  minBudget?: number;
  maxBudget?: number;
  minRating?: number;
  dealSensitivity: DealSensitivity;
  priceSensitivity: PriceSensitivity;
  availabilityPreference: AvailabilityPreference;
  currency?: CurrencyCode | string;
  createdAt?: string;
  updatedAt?: string;
}

export interface UpdateShoppingPreferenceRequest {
  preferredCategories?: string[];
  preferredBrands?: string[];
  minBudget?: number;
  maxBudget?: number;
  minRating?: number;
  dealSensitivity?: DealSensitivity;
  priceSensitivity?: PriceSensitivity;
  availabilityPreference?: AvailabilityPreference;
  currency?: CurrencyCode | string;
}

// Phase 9: Intelligent Shopping Assistant & Decision Support
export interface GroundedEvidenceItem {
  productId: string;
  productName: string;
  brand?: string;
  category?: string;
  currentPrice: number;
  originalPrice?: number;
  discountPercentage?: number;
  sellersCount?: number;
  dealQuality?: string;
  buyConfidenceScore?: number;
  buyRecommendation?: string;
  sourceUrl?: string;
  notes?: string;
  imageUrl?: string;
  currency?: string;
  currencySymbol?: string;
}


export interface PersonalizationReasoningItem {
  factor: string;
  explanation: string;
  confidenceScore: number;
}

export interface TradeOffItem {
  dimension: string;
  pro: string;
  con: string;
}

export interface AssistantAction {
  type: string;
  label: string;
  targetId?: string;
  actionUrl?: string;
}

export type AssistantMatchClassification =
  | 'EXACT_MATCH'
  | 'CLOSE_MATCHES'
  | 'NO_MATCH'
  | 'CATEGORY_RESULTS';

export interface AssistantEvidenceBundle {
  groundedProducts: GroundedEvidenceItem[];
  personalizationFactors: PersonalizationReasoningItem[];
  tradeOffs: TradeOffItem[];
  unknownOrInsufficientDataNotes: string[];
  suggestedActions: AssistantAction[];
  matchClassification?: AssistantMatchClassification;
  requestedEntity?: string;
}

export interface AssistantMessageDTO {
  id: string;
  role: 'USER' | 'ASSISTANT' | 'SYSTEM';
  content: string;
  intent?: string;
  evidenceBundle?: AssistantEvidenceBundle;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  payload?: any;
  createdAt: string;
}

export interface AssistantConversationDTO {
  id: string;
  userId: string;
  title: string;
  createdAt: string;
  updatedAt: string;
  messages: AssistantMessageDTO[];
}

export interface AssistantResponseDTO {
  conversationId: string;
  messageId: string;
  response: string;
  intent: string;
  matchClassification?: AssistantMatchClassification;
  requestedEntity?: string;
  evidenceBundle: AssistantEvidenceBundle;
  suggestedPrompts: string[];
  actions: AssistantAction[];
  products?: GroundedEvidenceItem[];
}

// Alternative Finder Types (v1.2)
export type AlternativeType =
  | 'SIMILAR'
  | 'CHEAPER'
  | 'BETTER_VALUE'
  | 'PERFORMANCE_UPGRADE'
  | 'PREMIUM'
  | 'BUDGET_FALLBACK';

export type AlternativeMode = 'PRODUCT' | 'QUERY';

export type AlternativeEvidenceCategory =
  | 'PRICE'
  | 'SIMILARITY'
  | 'RATING'
  | 'DISCOUNT'
  | 'SELLER'
  | 'AVAILABILITY'
  | 'CATEGORY'
  | 'BRAND'
  | 'FEATURE'
  | 'VALUE';

export type AlternativeReasonCode =
  | 'SIMILAR_CATEGORY'
  | 'HIGH_SEMANTIC_SIMILARITY'
  | 'LOWER_PRICE'
  | 'HIGHER_RATING'
  | 'BETTER_DEAL'
  | 'IN_STOCK'
  | 'PREMIUM_PRICE_TIER'
  | 'BUDGET_SAVING'
  | 'BRAND_MATCH'
  | 'SAME_CATEGORY_LOWER_PRICE'
  | 'SIGNIFICANT_DISCOUNT'
  | 'SUPERIOR_PRICE_POSITION'
  | 'BUDGET_COMPLIANT'
  | 'COMPATIBLE_FEATURES';

export interface AlternativeEvidence {
  category: AlternativeEvidenceCategory | string;
  sourceValue?: string;
  candidateValue?: string;
  relationship?: string;
  confidence?: number;
  description?: string;
}

export interface SourceProductContext {
  id: string;
  name: string;
  brand?: string;
  category?: string;
  description?: string;
  imageUrl?: string;
  currentBestPrice?: number;
  originalPrice?: number;
  discountPercentage?: number;
  rating?: number;
  dealQuality?: DealQuality | string;
}

export interface PersonalizedAlternativeEvidenceReason {
  dimension?: string;
  reason?: string;
  scoreImpact?: number;
  evidenceType?: string;
}

export interface PersonalizedAlternativeEvidence {
  summary?: string;
  scoreAdjustment?: number;
  reasons?: PersonalizedAlternativeEvidenceReason[];
  supportingFactors?: string[];
  tradeOffs?: string[];
}

export interface AlternativeProduct {
  id: string;
  name: string;
  brand?: string;
  category?: string;
  description?: string;
  imageUrl?: string;
  archived?: boolean;
  createdAt?: string;
  updatedAt?: string;

  // Price & Availability
  currentBestPrice?: number;
  originalPrice?: number;
  discountPercentage?: number;
  prices?: ProductPrice[];
  inStock?: boolean;

  // Scoring & Comparison
  alternativeScore: number;
  semanticSimilarityScore?: number;
  relevanceScore?: number;
  rating?: number;
  priceDifference?: number;
  priceDifferencePercentage?: number;

  // Shopping Intelligence Signals
  dealQuality?: DealQuality | string;
  priceTrend?: PriceTrend | string;
  purchaseSignal?: PurchaseSignal | string;
  isHistoricalLow?: boolean;

  // Explainability & Badges
  badges?: string[];
  reasonCodes?: (AlternativeReasonCode | string)[];
  evidence?: AlternativeEvidence[];
  primaryExplanation?: string;

  // Personalization Intelligence (Phase 6.7)
  personalizedScore?: number;
  personalizationAdjustment?: number;
  personalizedEvidence?: PersonalizedAlternativeEvidence;
}

export interface AlternativeResponse {
  sourceProductContext?: SourceProductContext;
  alternativeType?: AlternativeType | string;
  executionMode?: AlternativeMode | string;
  query?: string;
  interpretedIntent?: unknown;
  totalFound: number;
  content: AlternativeProduct[];
  executionTimeMs?: number;
  availableCategories?: string[];
  availableBrands?: string[];
  appliedNotes?: string[];
}

export interface AlternativeParams {
  type?: AlternativeType;
  category?: string;
  brand?: string;
  minPrice?: number;
  maxPrice?: number;
  minRating?: number;
  minDiscount?: number;
  inStock?: boolean;
  minSemanticSimilarity?: number;
  sellerId?: string;
  limit?: number;
  personalized?: boolean;
}

export interface AlternativeQueryParams {
  type?: AlternativeType;
  category?: string;
  brand?: string;
  minPrice?: number;
  maxPrice?: number;
  minRating?: number;
  minDiscount?: number;
  inStock?: boolean;
  limit?: number;
  personalized?: boolean;
}

// ==========================================
// WU-14: Predictive Intelligence & Forecasting Types (ADR-04, ADR-05, ADR-08, ADR-09, ADR-13)
// ==========================================

export type ProbabilityCalibrationStatus =
  | 'CALIBRATED'
  | 'UNCALIBRATED'
  | 'PROVISIONAL_PARAMETRIC'
  | 'INSUFFICIENT_CALIBRATION_DATA';

export interface PredictivePricePoint {
  date: string; // ISO date YYYY-MM-DD
  price: number;
  isForecast: boolean;
  lowerBound80?: number | null;
  upperBound80?: number | null;
  lowerBound95?: number | null;
  upperBound95?: number | null;
}

export interface SimulationScenarios {
  buyNowPrice: number;
  expectedSavingsByDay: Record<number, number>; // day -> expected savings
  upwardPriceExposureByDay: Record<number, number>; // day -> financial risk
  dropProbability?: number | null;
}

export interface TimingDecision {
  signal: 'BUY_NOW' | 'WAIT' | 'MONITOR' | 'CONSIDER_ALTERNATIVE';
  confidenceScore: number;
  urgency: 'LOW' | 'MEDIUM' | 'HIGH';
  recommendedActionDate?: string;
  reasoning: string;
}

export interface PredictiveIntelligenceResponse {
  productId: string;
  isSimulated?: boolean; // Explicit provenance flag (ADR-13, ADR-17)
  observationCount: number; // Genuine N
  isDiscontinuous?: boolean;
  isStaleBaseline?: boolean;
  calibrationStatus: ProbabilityCalibrationStatus;
  historicalPoints: Array<{ date: string; price: number; provenance?: string }>;
  forecastPoints?: PredictivePricePoint[];
  simulationScenarios?: SimulationScenarios;
  timingDecision?: TimingDecision;
  status: 'SUCCESS' | 'INSUFFICIENT_DATA';
  message?: string;
}

// ==========================================
// WU-14: Shopping Plans Domain Types (ADR-11)
// ==========================================

export type ShoppingPlanStatus =
  | 'PLANNING'
  | 'ACTIVE'
  | 'COMPLETED'
  | 'ARCHIVED'
  | 'CANCELLED';

export type ShoppingPlanItemStatus =
  | 'CONSIDERING'
  | 'WAITING_FOR_SIGNAL'
  | 'READY_TO_BUY'
  | 'PURCHASED'
  | 'REJECTED';

export interface ShoppingPlanItem {
  id: string;
  planId: string;
  productId?: string;
  productName: string;
  brand?: string;
  category?: string;
  imageUrl?: string;
  targetPrice?: number;
  currentPrice?: number;
  bestOfferUrl?: string;
  sellerName?: string;
  status: ShoppingPlanItemStatus;
  notes?: string;
  priority?: 'LOW' | 'MEDIUM' | 'HIGH';
  addedAt: string;
  updatedAt?: string;
}

export interface ShoppingPlan {
  id: string;
  userId?: string;
  title: string;
  category: string;
  targetDeadline?: string;
  maxBudget: number;
  currency?: CurrencyCode;
  status: ShoppingPlanStatus;
  items: ShoppingPlanItem[];
  totalEstimatedSpend?: number;
  projectedSavings?: number;
  createdAt: string;
  updatedAt: string;
}

export interface CreateShoppingPlanDTO {
  title: string;
  category: string;
  targetDeadline?: string;
  maxBudget: number;
  currency?: CurrencyCode;
  items?: Array<Omit<ShoppingPlanItem, 'id' | 'planId' | 'addedAt' | 'updatedAt'>>;
}

export interface UpdateShoppingPlanDTO {
  title?: string;
  category?: string;
  targetDeadline?: string;
  maxBudget?: number;
  status?: ShoppingPlanStatus;
}

export interface CreateShoppingPlanItemDTO {
  productId?: string;
  productName: string;
  brand?: string;
  category?: string;
  imageUrl?: string;
  targetPrice?: number;
  currentPrice?: number;
  bestOfferUrl?: string;
  sellerName?: string;
  status?: ShoppingPlanItemStatus;
  notes?: string;
  priority?: 'LOW' | 'MEDIUM' | 'HIGH';
}

export * from '../marketplace/types';

