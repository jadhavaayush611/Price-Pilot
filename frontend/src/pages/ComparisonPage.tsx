import React, { useEffect, useState, useCallback, useMemo } from 'react';
import { useSearchParams } from 'react-router-dom';
import { apiService } from '../services/api';
import type { ComparisonResponse, PredictiveIntelligenceResponse, ProductWithPrices, Product, SavedComparison } from '../types';
import { ComparisonTable } from '../components/comparison/ComparisonTable';
import { ComparisonSelector } from '../components/comparison/ComparisonSelector';
import { ComparisonSkeleton } from '../components/comparison/ComparisonSkeleton';
import { ShieldAlert, Layers } from 'lucide-react';
import { UUID_REGEX, parseValidUuids } from './comparisonUtils';

export const ComparisonPage: React.FC = () => {
  const [searchParams, setSearchParams] = useSearchParams();
  const idsParam = searchParams.get('ids') || '';
  const sessionParam = searchParams.get('sessionId') || '';

  const initialValidIds = useMemo(() => parseValidUuids(idsParam), [idsParam]);
  const [selectedIds, setSelectedIds] = useState<string[]>(initialValidIds);

  const [availableProducts, setAvailableProducts] = useState<(ProductWithPrices | Product)[]>([]);
  const [comparisonData, setComparisonData] = useState<ComparisonResponse | null>(null);
  const [predictiveByProduct, setPredictiveByProduct] = useState<Record<string, PredictiveIntelligenceResponse | null>>({});
  const [predictiveLoading, setPredictiveLoading] = useState<boolean>(false);
  const [savedComparisons, setSavedComparisons] = useState<SavedComparison[]>([]);
  const [loading, setLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  // Modal / Drawer state
  const [showSaveModal, setShowSaveModal] = useState<boolean>(false);
  const [showSavedDrawer, setShowSavedDrawer] = useState<boolean>(false);
  const [saveTitle, setSaveTitle] = useState<string>('');
  const [saveNotes, setSaveNotes] = useState<string>('');
  const [saving, setSaving] = useState<boolean>(false);
  const [saveStatusMsg, setSaveStatusMsg] = useState<string | null>(null);

  // Load saved comparisons list
  const loadSavedComparisonsList = useCallback(() => {
    apiService.getSavedComparisons()
      .then((res) => {
        if (res && res.content) {
          setSavedComparisons(res.content);
        }
      })
      .catch(() => {
        // Unauthenticated or no saved comparisons yet
      });
  }, []);

  // Initial load: available catalog products + saved comparisons
  useEffect(() => {
    apiService.getProducts(0, 50)
      .then((res) => {
        if (res && res.content) {
          setAvailableProducts(res.content);
        }
      })
      .catch(() => {
        setAvailableProducts([]);
      });

    loadSavedComparisonsList();
  }, [loadSavedComparisonsList]);

  // Keep state in sync with URL searchParams (e.g. on browser back/forward)
  useEffect(() => {
    const currentValid = parseValidUuids(idsParam);
    setSelectedIds((prev) => {
      const prevSorted = [...prev].sort().join(',');
      const currSorted = [...currentValid].sort().join(',');
      return prevSorted === currSorted ? prev : currentValid;
    });
  }, [idsParam]);

  // Handle comparison fetching
  useEffect(() => {
    if (sessionParam) {
      setLoading(true);
      setError(null);
      apiService.getComparisonSession(sessionParam)
        .then((data) => {
          setComparisonData(data);
          if (data.products && data.products.length > 0) {
            const valid = data.products.map((p) => p.id).filter((id) => UUID_REGEX.test(id));
            setSelectedIds(valid);
          }
        })
        .catch((err) => {
          setError(err?.response?.data?.message || 'Failed to load comparison session.');
          setComparisonData(null);
        })
        .finally(() => setLoading(false));
      return;
    }

    // If fewer than 2 valid IDs or more than 5, do not make comparison request
    if (selectedIds.length < 2 || selectedIds.length > 5) {
      setComparisonData(null);
      setLoading(false);
      return;
    }

    // Ensure all IDs are valid UUIDs before sending to backend
    const allValid = selectedIds.every((id) => UUID_REGEX.test(id));
    if (!allValid) {
      setError('Invalid product identifier detected. Only verified catalog UUIDs can be compared.');
      setComparisonData(null);
      setLoading(false);
      return;
    }

    setLoading(true);
    setError(null);

    apiService.getComparison(selectedIds)
      .then((data) => {
        setComparisonData(data);
      })
      .catch((err) => {
        setComparisonData(null);
        setError(err?.response?.data?.message || 'Failed to generate comparison for the selected products.');
      })
      .finally(() => setLoading(false));
  }, [selectedIds, sessionParam]);

  // Fetch authoritative WU-10 predictive intelligence for compared products
  useEffect(() => {
    const products = comparisonData?.products;
    if (!products || products.length === 0) {
      setPredictiveByProduct({});
      setPredictiveLoading(false);
      return;
    }

    let isActive = true;
    setPredictiveLoading(true);
    Promise.allSettled(products.map((p) => apiService.getPredictiveIntelligence(p.id)))
      .then((results) => {
        if (!isActive) return;
        const map: Record<string, PredictiveIntelligenceResponse | null> = {};
        products.forEach((p, idx) => {
          const res = results[idx];
          map[p.id] = res.status === 'fulfilled' ? res.value : null;
        });
        setPredictiveByProduct(map);
      })
      .finally(() => {
        if (isActive) {
          setPredictiveLoading(false);
        }
      });

    return () => {
      isActive = false;
    };
  }, [comparisonData]);

  const handleSelectionChange = (newIds: string[]) => {
    const validOnly = parseValidUuids(newIds.join(','));
    setSelectedIds(validOnly);
    if (validOnly.length > 0) {
      setSearchParams({ ids: validOnly.join(',') }, { replace: true });
    } else {
      setSearchParams({}, { replace: true });
    }
  };

  const handleSaveComparison = async () => {
    if (!saveTitle.trim()) return;
    setSaving(true);
    setSaveStatusMsg(null);
    try {
      await apiService.saveComparison({
        productIds: selectedIds,
        name: saveTitle.trim(),
        notes: saveNotes.trim(),
      });
      setSaveStatusMsg('Comparison saved successfully!');
      setShowSaveModal(false);
      setSaveTitle('');
      setSaveNotes('');
      loadSavedComparisonsList();
    } catch (err: unknown) {
      const errorMsg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message;
      setSaveStatusMsg(errorMsg || 'Failed to save comparison. Please ensure you are logged in.');
    } finally {
      setSaving(false);
    }
  };

  const handleDeleteSaved = async (id: string) => {
    try {
      await apiService.deleteSavedComparison(id);
      loadSavedComparisonsList();
    } catch (err: unknown) {
      const errorMsg = (err as { response?: { data?: { message?: string } } })?.response?.data?.message;
      alert(errorMsg || 'Failed to delete saved comparison.');
    }
  };

  const handleLoadSaved = (saved: SavedComparison) => {
    const valid = parseValidUuids(saved.productIds?.join(','));
    if (valid.length > 0) {
      handleSelectionChange(valid);
      setShowSavedDrawer(false);
    }
  };

  return (
    <div className="space-y-8 max-w-7xl mx-auto px-4 py-6">
      {/* Page Header */}
      <div className="flex flex-col md:flex-row md:items-center justify-between gap-4 border-b border-[var(--color-border)] pb-6">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-[var(--color-foreground)]">Compare Products</h1>
          <p className="text-[var(--color-muted-foreground)] text-xs mt-1">
            Compare 2 to 5 products side-by-side across pricing, ratings, seller availability, and specifications.
          </p>
        </div>

        {/* Action Toolbar */}
        <div className="flex flex-wrap items-center gap-2.5 sm:gap-3">
          <button
            onClick={() => setShowSavedDrawer(!showSavedDrawer)}
            className="px-4 py-2 text-xs font-semibold bg-[var(--color-surface-accent)] hover:bg-[var(--color-surface)] border border-[var(--color-border)] text-[var(--color-foreground)] rounded-xl transition-all flex items-center gap-2 shadow-sm"
          >
            <Layers className="w-3.5 h-3.5" />
            <span>Saved Comparisons</span>
            {savedComparisons.length > 0 && (
              <span className="px-1.5 py-0.5 rounded-full bg-emerald-500/15 text-emerald-700 dark:text-emerald-400 border border-emerald-500/30 text-[10px] font-mono">
                {savedComparisons.length}
              </span>
            )}
          </button>

          <button
            onClick={() => setShowSaveModal(true)}
            disabled={selectedIds.length < 2}
            className={`px-4 py-2 text-xs font-semibold rounded-xl transition-all flex items-center gap-2 shadow-sm ${
              selectedIds.length >= 2
                ? 'bg-[var(--color-primary)] hover:bg-[var(--color-primary-hover)] text-[var(--color-primary-foreground)]'
                : 'bg-[var(--color-surface-accent)] border border-[var(--color-border)] text-[var(--color-muted-foreground)]/60 cursor-not-allowed'
            }`}
          >
            <span>Save Comparison</span>
          </button>
        </div>
      </div>

      {/* Save Status Notification */}
      {saveStatusMsg && (
        <div className="p-3 rounded-lg bg-[var(--color-surface)] border border-emerald-500/40 text-emerald-700 dark:text-emerald-300 text-xs flex justify-between items-center shadow-sm">
          <span>{saveStatusMsg}</span>
          <button onClick={() => setSaveStatusMsg(null)} className="text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]">✕</button>
        </div>
      )}

      {/* Error Alert */}
      {error && (
        <div className="p-4 rounded-xl bg-red-950/20 border border-red-500/30 text-red-700 dark:text-red-300 text-sm flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <ShieldAlert className="w-5 h-5 text-red-500 shrink-0" />
            <span>{error}</span>
          </div>
          <button onClick={() => setError(null)} className="text-red-500 font-bold hover:text-red-700 dark:hover:text-red-200">✕</button>
        </div>
      )}

      {/* Saved Comparisons Drawer */}
      {showSavedDrawer && (
        <div className="p-5 bg-[var(--color-surface)] border border-[var(--color-border)] rounded-2xl space-y-4 shadow-xl animate-in fade-in duration-200">
          <div className="flex items-center justify-between border-b border-[var(--color-border)] pb-3">
            <h2 className="text-sm font-bold text-[var(--color-foreground)]">Your Saved Comparisons</h2>
            <button onClick={() => setShowSavedDrawer(false)} className="text-xs text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]">Close</button>
          </div>

          {savedComparisons.length === 0 ? (
            <p className="text-xs text-[var(--color-muted-foreground)] py-4 text-center">No saved comparisons found. Create and save comparisons above.</p>
          ) : (
            <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-3">
              {savedComparisons.map((saved) => (
                <div key={saved.id} className="p-3 bg-[var(--color-surface-accent)]/60 border border-[var(--color-border)] rounded-xl space-y-2 flex flex-col justify-between">
                  <div>
                    <div className="flex items-center justify-between">
                      <h3 className="text-xs font-bold text-[var(--color-foreground)] truncate">{saved.name}</h3>
                      <span className="text-[10px] text-[var(--color-muted-foreground)] font-mono">
                        {new Date(saved.createdAt).toLocaleDateString()}
                      </span>
                    </div>
                    {saved.notes && <p className="text-[11px] text-[var(--color-muted-foreground)] mt-1 line-clamp-2">{saved.notes}</p>}
                    <p className="text-[10px] text-emerald-600 dark:text-emerald-400 font-mono mt-1">
                      {saved.productIds?.length || 0} Products compared
                    </p>
                  </div>

                  <div className="flex items-center justify-between pt-2 border-t border-[var(--color-border)]">
                    <button
                      onClick={() => handleLoadSaved(saved)}
                      className="px-2.5 py-1 bg-emerald-500/15 hover:bg-emerald-500/25 text-emerald-700 dark:text-emerald-300 border border-emerald-500/30 rounded text-[11px] font-semibold transition-colors"
                    >
                      Load Comparison
                    </button>
                    <button
                      onClick={() => handleDeleteSaved(saved.id)}
                      className="px-2.5 py-1 bg-[var(--color-surface)] hover:bg-red-500/15 hover:text-red-700 dark:hover:text-red-300 text-[var(--color-muted-foreground)] border border-[var(--color-border)] rounded text-[11px] transition-colors"
                    >
                      Delete
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {/* Interactive Product Selector */}
      <ComparisonSelector
        availableProducts={availableProducts}
        selectedIds={selectedIds}
        onSelect={handleSelectionChange}
      />

      {/* Table / Skeleton / Empty State */}
      {loading ? (
        <ComparisonSkeleton />
      ) : comparisonData ? (
        <ComparisonTable
          comparison={comparisonData}
          predictiveByProduct={predictiveByProduct}
          predictiveLoading={predictiveLoading}
          onRemoveProduct={(id) => handleSelectionChange(selectedIds.filter(i => i !== id))}
        />
      ) : selectedIds.length === 1 ? (
        <div className="p-12 text-center bg-[var(--color-surface)] border border-[var(--color-border)] rounded-xl text-[var(--color-muted-foreground)] space-y-2">
          <p className="text-[var(--color-foreground)] font-semibold text-sm">1 product selected</p>
          <p className="text-xs text-[var(--color-muted-foreground)]">Select at least 1 more product from the catalog above to view side-by-side comparison.</p>
        </div>
      ) : (
        <div className="p-12 text-center bg-[var(--color-surface)] border border-[var(--color-border)] rounded-xl text-[var(--color-muted-foreground)] space-y-2">
          <p className="text-[var(--color-foreground)] font-semibold">Select 2 to 5 products above to compare features and prices.</p>
        </div>
      )}

      {/* Save Modal */}
      {showSaveModal && (
        <div className="fixed inset-0 bg-black/60 backdrop-blur-sm z-50 flex items-center justify-center p-4">
          <div className="bg-[var(--color-surface)] border border-[var(--color-border)] rounded-2xl max-w-md w-full p-6 space-y-4 shadow-2xl">
            <h3 className="text-base font-bold text-[var(--color-foreground)]">Save Product Comparison</h3>
            <p className="text-xs text-[var(--color-muted-foreground)]">Save this comparison configuration to access it anytime in your saved comparisons.</p>

            <div className="space-y-3">
              <div>
                <label className="text-xs font-semibold text-[var(--color-foreground)] block mb-1">Comparison Title</label>
                <input
                  type="text"
                  placeholder="e.g. Flagship Headphones Comparison"
                  value={saveTitle}
                  onChange={(e) => setSaveTitle(e.target.value)}
                  className="w-full px-3 py-2 text-xs bg-[var(--color-surface-accent)] border border-[var(--color-border)] rounded-lg text-[var(--color-foreground)] placeholder:text-[var(--color-muted-foreground)]/60 focus:outline-none focus:border-[var(--color-primary)]"
                />
              </div>

              <div>
                <label className="text-xs font-semibold text-[var(--color-foreground)] block mb-1">Notes (Optional)</label>
                <textarea
                  placeholder="e.g. Comparing noise cancellation and battery life..."
                  value={saveNotes}
                  onChange={(e) => setSaveNotes(e.target.value)}
                  rows={3}
                  className="w-full px-3 py-2 text-xs bg-[var(--color-surface-accent)] border border-[var(--color-border)] rounded-lg text-[var(--color-foreground)] placeholder:text-[var(--color-muted-foreground)]/60 focus:outline-none focus:border-[var(--color-primary)]"
                />
              </div>
            </div>

            <div className="flex items-center justify-end gap-2 pt-2 border-t border-[var(--color-border)]">
              <button
                onClick={() => setShowSaveModal(false)}
                className="px-4 py-2 text-xs bg-[var(--color-surface-accent)] hover:bg-[var(--color-surface)] border border-[var(--color-border)] text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)] rounded-lg transition-colors"
              >
                Cancel
              </button>
              <button
                onClick={handleSaveComparison}
                disabled={saving || !saveTitle.trim()}
                className="px-4 py-2 text-xs font-bold bg-[var(--color-primary)] hover:bg-[var(--color-primary-hover)] text-[var(--color-primary-foreground)] rounded-lg transition-all disabled:opacity-50"
              >
                {saving ? 'Saving...' : 'Confirm & Save'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export default ComparisonPage;
