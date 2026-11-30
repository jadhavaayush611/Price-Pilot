import React, { lazy, Suspense } from 'react';
import { BrowserRouter as Router, Routes, Route } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Layout } from './components/Layout';
import { AmbientBackground } from './components/ambient/AmbientBackground.tsx';
import { AuthProvider } from './context/AuthContext';
import { ThemeProvider } from './context/ThemeContext';
import { ProtectedRoute } from './components/ProtectedRoute';
import { ErrorBoundary } from './components/ErrorBoundary';
import { initWebVitals } from './lib/webVitals';

// Initialize Web Vitals listener
initWebVitals();

// Lazy-load page components for optimal code splitting & bundle size reduction
const LandingPage = lazy(() => import('./pages/LandingPage'));
const SearchPage = lazy(() => import('./pages/SearchPage'));
const ProductPage = lazy(() => import('./pages/ProductPage'));
const TrendingProductsPage = lazy(() => import('./pages/TrendingProductsPage'));
const ProductManagementPage = lazy(() => import('./pages/ProductManagementPage').then(m => ({ default: m.ProductManagementPage })));
const SellerManagementPage = lazy(() => import('./pages/SellerManagementPage').then(m => ({ default: m.SellerManagementPage })));
const PriceManagementPage = lazy(() => import('./pages/PriceManagementPage').then(m => ({ default: m.PriceManagementPage })));
const LoginPage = lazy(() => import('./pages/LoginPage'));
const RegisterPage = lazy(() => import('./pages/RegisterPage'));
const SavedProductsPage = lazy(() => import('./pages/SavedProductsPage'));
const WatchlistPage = lazy(() => import('./pages/WatchlistPage'));
const DashboardPage = lazy(() => import('./pages/DashboardPage'));
const AiAssistantPage = lazy(() => import('./pages/AiAssistantPage').then(m => ({ default: m.AiAssistantPage })));
const ComparisonPage = lazy(() => import('./pages/ComparisonPage'));
const AnalyticsPage = lazy(() => import('./pages/AnalyticsPage'));
const DashboardV2Page = lazy(() => import('./pages/DashboardV2Page'));
const PreferencesPage = lazy(() => import('./pages/PreferencesPage'));
const RecommendationsPage = lazy(() => import('./pages/RecommendationsPage'));
const AlternativesPage = lazy(() => import('./pages/AlternativesPage'));
const ShoppingPlansPage = lazy(() => import('./pages/ShoppingPlansPage'));

// Create TanStack Query Client with optimal caching configuration
const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      refetchOnWindowFocus: false,
      retry: 1,
      staleTime: 1000 * 60 * 5, // 5 minutes fresh cache
      gcTime: 1000 * 60 * 15,    // 15 minutes garbage collection time
    },
  },
});

const PageLoader: React.FC = () => (
  <div className="flex items-center justify-center min-h-[400px] w-full">
    <div className="h-8 w-8 rounded-full border-2 border-[var(--color-border)] border-t-[var(--color-primary)] animate-spin" />
  </div>
);

export const App: React.FC = () => {
  return (
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <AuthProvider>
        <Router>
          <ErrorBoundary>
            <AmbientBackground />
            <Layout>
              <Suspense fallback={<PageLoader />}>
                <Routes>
                {/* Public Routes */}
                <Route path="/" element={<LandingPage />} />
                <Route path="/search" element={<SearchPage />} />
                <Route path="/product/:id" element={<ProductPage />} />
                <Route path="/product/:id/alternatives" element={<AlternativesPage />} />
                <Route path="/alternatives" element={<AlternativesPage />} />
                <Route path="/trending" element={<TrendingProductsPage />} />
                <Route path="/compare" element={<ComparisonPage />} />
                <Route path="/analytics" element={<AnalyticsPage />} />
                <Route path="/analytics/:productId" element={<AnalyticsPage />} />
                <Route path="/recommendations" element={<RecommendationsPage />} />
                <Route path="/recommendations/personalized" element={<RecommendationsPage />} />
                <Route path="/login" element={<LoginPage />} />
                <Route path="/register" element={<RegisterPage />} />
                <Route
                  path="/dashboard/v2"
                  element={
                    <ProtectedRoute>
                      <DashboardV2Page />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/saved-products"
                  element={
                    <ProtectedRoute>
                      <SavedProductsPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/watchlist"
                  element={
                    <ProtectedRoute>
                      <WatchlistPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/dashboard"
                  element={
                    <ProtectedRoute>
                      <DashboardPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/assistant"
                  element={
                    <ProtectedRoute>
                      <AiAssistantPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/plans"
                  element={
                    <ProtectedRoute>
                      <ShoppingPlansPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/shopping-plans"
                  element={
                    <ProtectedRoute>
                      <ShoppingPlansPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/settings/preferences"
                  element={
                    <ProtectedRoute>
                      <PreferencesPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/preferences"
                  element={
                    <ProtectedRoute>
                      <PreferencesPage />
                    </ProtectedRoute>
                  }
                />

                {/* Admin Protected Routes */}
                <Route
                  path="/admin/products"
                  element={
                    <ProtectedRoute adminOnly={true}>
                      <ProductManagementPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/admin/sellers"
                  element={
                    <ProtectedRoute adminOnly={true}>
                      <SellerManagementPage />
                    </ProtectedRoute>
                  }
                />
                <Route
                  path="/admin/prices"
                  element={
                    <ProtectedRoute adminOnly={true}>
                      <PriceManagementPage />
                    </ProtectedRoute>
                  }
                />
              </Routes>
            </Suspense>
          </Layout>
        </ErrorBoundary>
      </Router>
    </AuthProvider>
  </ThemeProvider>
</QueryClientProvider>
);
};

export default App;
