import React, { useState, useEffect, useMemo } from 'react';
import { GlassPanel } from '../components/common/GlassPanel';
import {
  ClipboardList,
  Plus,
  RefreshCw,
  ShoppingBag,
  Archive,
  X,
  Target,
  ShieldAlert,
  AlertTriangle
} from 'lucide-react';
import { apiService, demoShoppingPlansStore } from '../services/api';
import type {
  ShoppingPlan,
  ShoppingPlanStatus,
  ShoppingPlanItemStatus,
  CreateShoppingPlanDTO,
  CreateShoppingPlanItemDTO
} from '../types';
import { formatPrice, getDisplayPrice, convertToUsd, getSavedCurrency, type CurrencyCode } from '../currency';
import { SIMULATED_DATA_WATERMARK } from '../fixtures/predictiveFixtures';

export interface ShoppingPlansPageProps {
  initialPlans?: ShoppingPlan[];
  initialDemoMode?: boolean;
}

export const ShoppingPlansPage: React.FC<ShoppingPlansPageProps> = ({
  initialPlans,
  initialDemoMode = false,
}) => {
  const [plans, setPlans] = useState<ShoppingPlan[]>(
    initialPlans || (initialDemoMode ? demoShoppingPlansStore.init() : [])
  );
  const [loading, setLoading] = useState<boolean>(!initialPlans && !initialDemoMode);
  const [isBackendUnavailable, setIsBackendUnavailable] = useState<boolean>(false);
  const [backendErrorMessage, setBackendErrorMessage] = useState<string | null>(null);
  const [isDemoSandbox, setIsDemoSandbox] = useState<boolean>(initialDemoMode);
  const [mutationError, setMutationError] = useState<string | null>(null);
  const [recalculating, setRecalculating] = useState<boolean>(false);

  const [selectedPlanId, setSelectedPlanId] = useState<string | null>(
    (initialPlans && initialPlans.length > 0) ? initialPlans[0].id : (initialDemoMode && plans.length > 0 ? plans[0].id : null)
  );
  const [currency] = useState<CurrencyCode>(getSavedCurrency());
  const [statusFilter, setStatusFilter] = useState<ShoppingPlanStatus | 'ALL'>('ALL');

  // Modals state
  const [isCreateModalOpen, setIsCreateModalOpen] = useState<boolean>(false);
  const [isAddItemModalOpen, setIsAddItemModalOpen] = useState<boolean>(false);
  const [isEditBudgetModalOpen, setIsEditBudgetModalOpen] = useState<boolean>(false);
  const [actionError, setActionError] = useState<string | null>(null);

  // Form states for new plan (aligned to CreateShoppingPlanRequestDTO: name, description, budgetLimit)
  const [newPlanName, setNewPlanName] = useState('');
  const [newPlanDescription, setNewPlanDescription] = useState('');
  const [newPlanBudget, setNewPlanBudget] = useState('1000');

  // Form state for editing budget
  const [editBudgetAmount, setEditBudgetAmount] = useState('');

  // Form states for new item (aligned to AddShoppingPlanItemRequestDTO: productId, quantity, targetPrice)
  const [newItemProductId, setNewItemProductId] = useState('');
  const [newItemQuantity, setNewItemQuantity] = useState('1');
  const [newItemTargetPrice, setNewItemTargetPrice] = useState('');

  // Load plans on mount with strict server authority
  useEffect(() => {
    if (initialPlans || initialDemoMode) return;
    let isMounted = true;
    setLoading(true);

    apiService.getShoppingPlans()
      .then((data) => {
        if (!isMounted) return;
        setPlans(data);
        setIsBackendUnavailable(false);
        setIsDemoSandbox(false);
        if (data.length > 0) {
          setSelectedPlanId(data[0].id);
        }
      })
      .catch((err) => {
        if (!isMounted) return;
        console.warn('Backend shopping-plans endpoint unavailable:', err);
        setIsBackendUnavailable(true);
        setBackendErrorMessage(
          err?.response?.data?.message || err?.message || 'Backend endpoint /api/v1/shopping-plans is currently unavailable.'
        );
      })
      .finally(() => {
        if (isMounted) setLoading(false);
      });

    return () => {
      isMounted = false;
    };
  }, [initialPlans, initialDemoMode]);

  const handleEnterDemoSandbox = () => {
    setIsDemoSandbox(true);
    const demoPlans = demoShoppingPlansStore.init();
    setPlans(demoPlans);
    if (demoPlans.length > 0) {
      setSelectedPlanId(demoPlans[0].id);
    }
  };

  const filteredPlans = useMemo(() => {
    if (statusFilter === 'ALL') return plans;
    return plans.filter(p => p.status === statusFilter);
  }, [plans, statusFilter]);

  const activePlan = useMemo(() => {
    return plans.find(p => p.id === selectedPlanId) || filteredPlans[0] || null;
  }, [plans, selectedPlanId, filteredPlans]);

  // Handler: Create Plan
  const handleCreatePlan = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newPlanName.trim()) {
      setActionError('Plan name is required');
      return;
    }
    const budgetNum = newPlanBudget.trim() ? parseFloat(newPlanBudget) : undefined;
    if (budgetNum !== undefined && (!Number.isFinite(budgetNum) || budgetNum <= 0)) {
      setActionError('Budget limit must be positive');
      return;
    }

    const budgetInUsd = budgetNum !== undefined ? Number(convertToUsd(budgetNum, currency).toFixed(2)) : undefined;

    try {
      const payload: CreateShoppingPlanDTO = {
        name: newPlanName.trim(),
        description: newPlanDescription.trim() || undefined,
        budgetLimit: budgetInUsd,
      };

      const created = isDemoSandbox
        ? demoShoppingPlansStore.createPlan(payload)
        : await apiService.createShoppingPlan(payload);

      setPlans(prev => [created, ...prev]);
      setSelectedPlanId(created.id);
      setIsCreateModalOpen(false);
      setNewPlanName('');
      setNewPlanDescription('');
      setNewPlanBudget('1000');
      setActionError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setActionError(errorObj.response?.data?.message || errorObj.message || 'Server rejected plan creation.');
    }
  };

  // Handler: Update Plan Status (PATCH /api/v1/shopping-plans/{id})
  const handleUpdatePlanStatus = async (planId: string, nextStatus: ShoppingPlanStatus) => {
    try {
      const updated = isDemoSandbox
        ? demoShoppingPlansStore.updatePlan(planId, { status: nextStatus })
        : await apiService.updateShoppingPlan(planId, { status: nextStatus });

      setPlans(prev => prev.map(p => p.id === planId ? updated : p));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setMutationError(errorObj.response?.data?.message || errorObj.message || 'Server rejected plan status update.');
    }
  };

  // Handler: Archive Plan (PATCH /api/v1/shopping-plans/{id} with { status: 'ARCHIVED' })
  const handleArchivePlan = async (planId: string) => {
    if (!window.confirm('Archive this shopping plan? Archived plans are terminal and read-only.')) return;
    try {
      const updated = isDemoSandbox
        ? demoShoppingPlansStore.archivePlan(planId)
        : await apiService.archiveShoppingPlan(planId);

      setPlans(prev => prev.map(p => p.id === planId ? updated : p));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setMutationError(errorObj.response?.data?.message || errorObj.message || 'Server rejected plan archival.');
    }
  };

  // Handler: Recalculate Plan (POST /api/v1/shopping-plans/{id}/recalculate)
  const handleRecalculatePlan = async (planId: string) => {
    setRecalculating(true);
    try {
      const updated = isDemoSandbox
        ? demoShoppingPlansStore.recalculatePlan(planId)
        : await apiService.recalculateShoppingPlan(planId);

      setPlans(prev => prev.map(p => p.id === planId ? updated : p));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setMutationError(errorObj.response?.data?.message || errorObj.message || 'Server rejected plan recalculation.');
    } finally {
      setRecalculating(false);
    }
  };

  // Handler: Update Plan Budget (PATCH /api/v1/shopping-plans/{id})
  const handleUpdateBudget = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activePlan) return;
    const budgetNum = parseFloat(editBudgetAmount);
    if (!Number.isFinite(budgetNum) || budgetNum <= 0) {
      setActionError('Valid positive budget is required');
      return;
    }
    const budgetInUsd = Number(convertToUsd(budgetNum, currency).toFixed(2));
    try {
      const updated = isDemoSandbox
        ? demoShoppingPlansStore.updatePlan(activePlan.id, { budgetLimit: budgetInUsd })
        : await apiService.updateShoppingPlan(activePlan.id, { budgetLimit: budgetInUsd });

      setPlans(prev => prev.map(p => p.id === activePlan.id ? updated : p));
      setIsEditBudgetModalOpen(false);
      setMutationError(null);
      setActionError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setActionError(errorObj.response?.data?.message || errorObj.message || 'Server rejected budget update.');
    }
  };

  // Handler: Add Item to Plan (POST /api/v1/shopping-plans/{id}/items)
  const handleAddItem = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activePlan) return;
    if (!newItemProductId.trim()) {
      setActionError('Catalog product ID (UUID) is required');
      return;
    }
    const qty = parseInt(newItemQuantity, 10);
    if (!Number.isFinite(qty) || qty < 1) {
      setActionError('Quantity must be at least 1');
      return;
    }

    try {
      const targetP = parseFloat(newItemTargetPrice);
      const targetPriceInUsd = Number.isFinite(targetP) && targetP > 0
        ? Number(convertToUsd(targetP, currency).toFixed(2))
        : undefined;

      const itemDTO: CreateShoppingPlanItemDTO = {
        productId: newItemProductId.trim(),
        quantity: qty,
        targetPrice: targetPriceInUsd,
      };

      const updatedPlan = isDemoSandbox
        ? demoShoppingPlansStore.addItem(activePlan.id, itemDTO)
        : await apiService.addShoppingPlanItem(activePlan.id, itemDTO);

      setPlans(prev => prev.map(p => p.id === activePlan.id ? updatedPlan : p));
      setIsAddItemModalOpen(false);
      setNewItemProductId('');
      setNewItemQuantity('1');
      setNewItemTargetPrice('');
      setActionError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setActionError(errorObj.response?.data?.message || errorObj.message || 'Failed to add item to plan.');
    }
  };

  // Handler: Mark Item Purchased (POST /api/v1/shopping-plans/{id}/items/{itemId}/purchase)
  const handleMarkItemPurchased = async (itemId: string) => {
    if (!activePlan) return;
    try {
      const updatedPlan = isDemoSandbox
        ? demoShoppingPlansStore.markItemPurchased(activePlan.id, itemId)
        : await apiService.markShoppingPlanItemPurchased(activePlan.id, itemId);

      setPlans(prev => prev.map(p => p.id === activePlan.id ? updatedPlan : p));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setMutationError(errorObj.response?.data?.message || errorObj.message || 'Server rejected purchase transition.');
    }
  };

  // Handler: Remove Item (DELETE /api/v1/shopping-plans/{id}/items/{itemId})
  const handleRemoveItem = async (itemId: string) => {
    if (!activePlan) return;
    try {
      const updatedPlan = isDemoSandbox
        ? demoShoppingPlansStore.removeItem(activePlan.id, itemId)
        : await apiService.removeShoppingPlanItem(activePlan.id, itemId);

      setPlans(prev => prev.map(p => p.id === activePlan.id ? updatedPlan : p));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { response?: { data?: { message?: string } }; message?: string };
      setMutationError(errorObj.response?.data?.message || errorObj.message || 'Server rejected item removal.');
    }
  };

  const renderPlanStatusBadge = (status: ShoppingPlanStatus) => {
    switch (status) {
      case 'DRAFT':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">Draft</span>;
      case 'ACTIVE':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">Active</span>;
      case 'PAUSED':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">Paused</span>;
      case 'COMPLETED':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">Completed</span>;
      case 'ARCHIVED':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-zinc-500/15 text-zinc-300 border border-zinc-500/30">Archived</span>;
    }
  };

  const renderItemStatusBadge = (status: ShoppingPlanItemStatus) => {
    switch (status) {
      case 'BUY_NOW_RECOMMENDED':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/40">Buy Now Recommended</span>;
      case 'PENDING_PRICE_DROP':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">Pending Price Drop</span>;
      case 'PURCHASED':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-teal-500/15 text-teal-300 border border-teal-500/30">Purchased</span>;
      case 'REMOVED':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-zinc-700/30 text-zinc-400 border border-zinc-700/50">Removed</span>;
    }
  };

  const totalCost = activePlan ? getDisplayPrice(activePlan.totalEstimatedCost || 0, currency) : 0;
  const budgetLimit = activePlan?.budgetLimit != null ? getDisplayPrice(activePlan.budgetLimit, currency) : 0;
  const budgetRatio = budgetLimit > 0 ? Math.min(totalCost / budgetLimit, 1.5) : 0;
  const isOverBudget = budgetLimit > 0 && totalCost > budgetLimit;
  const remainingBudget = budgetLimit - totalCost;
  const planAllowsMutations = activePlan
    ? activePlan.status === 'DRAFT' || activePlan.status === 'ACTIVE' || activePlan.status === 'PAUSED'
    : false;

  return (
    <div className="flex flex-col gap-8 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-8 w-full">
      {/* Top Banner */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--glass-border)] pb-6">
        <div className="flex items-center gap-3">
          <div className="p-3 rounded-2xl bg-indigo-500/15 border border-indigo-500/30 text-indigo-400 shadow-glow-indigo/20">
            <ClipboardList className="w-6 h-6" />
          </div>
          <div>
            <div className="flex items-center gap-2.5 flex-wrap">
              <h1 className="text-2xl sm:text-3xl font-extrabold tracking-tight text-[var(--color-foreground)]">
                Shopping Plans &amp; Shortlists
              </h1>
              <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">
                ADR-11 Spec
              </span>
            </div>
            <p className="text-xs sm:text-sm text-[var(--color-muted-foreground)] mt-1">
              Structured shopping plans, calibrated purchase recommendations, and canonical lifecycle tracking.
            </p>
          </div>
        </div>

        <div className="flex items-center gap-3">
          {isDemoSandbox && (
            <span className="px-2.5 py-1 rounded-lg text-[10px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">
              {SIMULATED_DATA_WATERMARK}
            </span>
          )}
          {(!isBackendUnavailable || isDemoSandbox) && (
            <button
              type="button"
              onClick={() => setIsCreateModalOpen(true)}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl text-xs font-bold bg-cyan-500 hover:bg-cyan-400 text-black shadow-glow-cyan/30 active:scale-95 transition-all cursor-pointer"
            >
              <Plus className="w-4 h-4" />
              <span>Create New Plan</span>
            </button>
          )}
        </div>
      </div>

      {isDemoSandbox && (
        <div className="p-4 rounded-2xl bg-amber-500/10 border border-amber-500/30 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs text-amber-300">
          <div className="flex items-center gap-2.5">
            <AlertTriangle className="w-5 h-5 text-amber-400 shrink-0" />
            <span>
              <strong>Demo Sandbox Mode (Local Only):</strong> Plans and edits are stored temporarily in browser memory and are <strong>NOT</strong> saved to your PricePilot account.
            </span>
          </div>
          <span className="font-mono text-[10px] uppercase font-bold shrink-0">
            {SIMULATED_DATA_WATERMARK}
          </span>
        </div>
      )}

      {loading ? (
        <div className="grid grid-cols-1 md:grid-cols-3 gap-6 animate-pulse">
          <div className="h-96 rounded-2xl bg-[var(--surface-muted)]/50 border border-[var(--border-subtle)]" />
          <div className="md:col-span-2 h-96 rounded-2xl bg-[var(--surface-muted)]/50 border border-[var(--border-subtle)]" />
        </div>
      ) : isBackendUnavailable && !isDemoSandbox ? (
        <GlassPanel variant="default" className="p-8 sm:p-12 text-center border-amber-500/30">
          <div className="max-w-lg mx-auto flex flex-col items-center gap-4">
            <div className="p-4 rounded-2xl bg-amber-500/10 border border-amber-500/30 text-amber-400">
              <ShieldAlert className="w-8 h-8" />
            </div>
            <h2 className="text-lg font-bold text-[var(--color-foreground)]">
              Shopping Plans Service Unavailable
            </h2>
            <p className="text-xs text-[var(--color-muted-foreground)] leading-relaxed">
              {backendErrorMessage || 'Could not reach the backend shopping plans API.'}
            </p>
            <button
              type="button"
              onClick={handleEnterDemoSandbox}
              className="px-4 py-2 rounded-xl text-xs font-bold bg-amber-500/20 text-amber-300 border border-amber-500/40 hover:bg-amber-500/30 cursor-pointer"
            >
              Open Demo Sandbox
            </button>
          </div>
        </GlassPanel>
      ) : plans.length === 0 ? (
        <GlassPanel variant="default" className="p-10 text-center">
          <div className="max-w-md mx-auto flex flex-col items-center gap-4">
            <p className="text-sm text-[var(--color-muted-foreground)]">
              You have no structured shopping plans yet.
            </p>
            <button
              type="button"
              onClick={() => setIsCreateModalOpen(true)}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl text-xs font-bold bg-cyan-500 hover:bg-cyan-400 text-black cursor-pointer"
            >
              <Plus className="w-4 h-4" />
              <span>Create First Plan</span>
            </button>
          </div>
        </GlassPanel>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
          {/* Left Column: Plans List */}
          <div className="lg:col-span-4 flex flex-col gap-4">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold uppercase tracking-wider text-[var(--color-muted-foreground)] font-mono">
                Your Plans ({filteredPlans.length})
              </h2>

              <select
                aria-label="Filter plans by status"
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value as ShoppingPlanStatus | 'ALL')}
                className="bg-[var(--surface-muted)] border border-[var(--border-subtle)] rounded-lg text-[11px] font-mono px-2.5 py-1 text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
              >
                <option value="ALL">All Statuses</option>
                <option value="DRAFT">Draft</option>
                <option value="ACTIVE">Active</option>
                <option value="PAUSED">Paused</option>
                <option value="COMPLETED">Completed</option>
                <option value="ARCHIVED">Archived</option>
              </select>
            </div>

            <div className="flex flex-col gap-3">
              {filteredPlans.map((plan) => {
                const isSelected = plan.id === activePlan?.id;
                const planSpend = getDisplayPrice(plan.totalEstimatedCost || 0, currency);
                const planBudget = plan.budgetLimit != null ? getDisplayPrice(plan.budgetLimit, currency) : null;

                return (
                  <button
                    key={plan.id}
                    type="button"
                    onClick={() => setSelectedPlanId(plan.id)}
                    className={`w-full text-left p-4 rounded-2xl transition-all border cursor-pointer ${
                      isSelected
                        ? 'bg-[var(--surface-muted)]/90 border-cyan-500/50 shadow-glow-cyan/15 ring-1 ring-cyan-500/30'
                        : 'bg-[var(--surface-muted)]/40 border-[var(--border-subtle)] hover:border-cyan-500/30 hover:bg-[var(--surface-muted)]/60'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2 mb-2">
                      <span className="text-xs font-mono text-[var(--color-muted-foreground)] uppercase">
                        {plan.currency}
                      </span>
                      {renderPlanStatusBadge(plan.status)}
                    </div>

                    <h3 className="text-sm font-bold text-[var(--color-foreground)] tracking-tight line-clamp-1 mb-2">
                      {plan.name}
                    </h3>

                    <div className="flex items-center justify-between text-xs font-mono pt-2 border-t border-[var(--border-subtle)]/50">
                      <span className="text-[var(--color-muted-foreground)]">
                        {plan.items.length} {plan.items.length === 1 ? 'item' : 'items'}
                      </span>
                      <span className="font-bold text-cyan-300">
                        {formatPrice(planSpend, currency)}
                        {planBudget !== null ? ` / ${formatPrice(planBudget, currency)}` : ''}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Right Column: Active Plan Detail */}
          {activePlan && (
            <div className="lg:col-span-8 flex flex-col gap-6">
              {mutationError && (
                <div className="p-3.5 rounded-2xl bg-rose-500/15 border border-rose-500/30 text-xs text-rose-300 flex items-center justify-between gap-3">
                  <span>{mutationError}</span>
                  <button
                    type="button"
                    onClick={() => setMutationError(null)}
                    className="text-rose-400 hover:text-rose-200 transition-colors p-1 cursor-pointer"
                    aria-label="Dismiss error"
                  >
                    <X className="w-4 h-4" />
                  </button>
                </div>
              )}

              <GlassPanel variant="glow-indigo" className="p-6 flex flex-col gap-5 border border-indigo-500/20">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
                  <div>
                    <div className="flex items-center gap-2 mb-1">
                      <span className="text-xs font-mono uppercase text-indigo-400">{activePlan.currency}</span>
                      <span>&bull;</span>
                      {renderPlanStatusBadge(activePlan.status)}
                    </div>
                    <h2 className="text-xl font-bold text-[var(--color-foreground)] tracking-tight">
                      {activePlan.name}
                    </h2>
                    {activePlan.description && (
                      <p className="text-xs text-[var(--color-muted-foreground)] mt-1">
                        {activePlan.description}
                      </p>
                    )}
                  </div>

                  <div className="flex items-center gap-2 self-start sm:self-auto flex-wrap">
                    {planAllowsMutations && (
                      <button
                        type="button"
                        disabled={recalculating}
                        onClick={() => handleRecalculatePlan(activePlan.id)}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-bold rounded-xl bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 hover:bg-cyan-500/30 transition-all cursor-pointer disabled:opacity-50"
                      >
                        <RefreshCw className={`w-3.5 h-3.5 ${recalculating ? 'animate-spin' : ''}`} />
                        <span>{recalculating ? 'Recalculating...' : 'Recalculate'}</span>
                      </button>
                    )}

                    {(activePlan.status === 'DRAFT' || activePlan.status === 'PAUSED') && (
                      <button
                        type="button"
                        onClick={() => handleUpdatePlanStatus(activePlan.id, 'ACTIVE')}
                        className="px-3 py-1.5 text-xs font-bold rounded-xl bg-indigo-500/20 text-indigo-300 border border-indigo-500/40 hover:bg-indigo-500/30 transition-all cursor-pointer"
                      >
                        Activate Plan
                      </button>
                    )}
                    {activePlan.status === 'ACTIVE' && (
                      <>
                        <button
                          type="button"
                          onClick={() => handleUpdatePlanStatus(activePlan.id, 'PAUSED')}
                          className="px-3 py-1.5 text-xs font-bold rounded-xl bg-amber-500/20 text-amber-300 border border-amber-500/40 hover:bg-amber-500/30 transition-all cursor-pointer"
                        >
                          Pause
                        </button>
                        <button
                          type="button"
                          onClick={() => handleUpdatePlanStatus(activePlan.id, 'COMPLETED')}
                          className="px-3 py-1.5 text-xs font-bold rounded-xl bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 hover:bg-emerald-500/30 transition-all cursor-pointer"
                        >
                          Mark Completed
                        </button>
                      </>
                    )}
                    {activePlan.status !== 'ARCHIVED' && (
                      <button
                        type="button"
                        onClick={() => handleArchivePlan(activePlan.id)}
                        className="p-2 text-xs rounded-xl bg-zinc-500/10 text-zinc-300 border border-zinc-500/30 hover:bg-zinc-500/20 transition-all cursor-pointer"
                        title="Archive Plan"
                        aria-label="Archive Plan"
                      >
                        <Archive className="w-4 h-4" />
                      </button>
                    )}
                  </div>
                </div>

                {/* Plan Metrics Grid */}
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)]">
                    <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Estimated Cost</span>
                    <span className={`text-base font-bold font-mono ${isOverBudget ? 'text-rose-400' : 'text-cyan-300'}`}>
                      {formatPrice(totalCost, currency)}
                    </span>
                  </div>

                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)] flex flex-col justify-between">
                    <div>
                      <div className="flex items-center justify-between">
                        <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Budget Limit</span>
                        {activePlan.status !== 'ARCHIVED' && (
                          <button
                            type="button"
                            onClick={() => {
                              setEditBudgetAmount(budgetLimit > 0 ? budgetLimit.toString() : '');
                              setActionError(null);
                              setIsEditBudgetModalOpen(true);
                            }}
                            className="text-[10px] font-mono text-cyan-400 hover:text-cyan-300 underline cursor-pointer"
                            title="Edit Budget Limit"
                          >
                            Edit
                          </button>
                        )}
                      </div>
                      <span className="text-base font-bold font-mono text-[var(--color-foreground)]">
                        {budgetLimit > 0 ? formatPrice(budgetLimit, currency) : 'Unassigned'}
                      </span>
                    </div>
                  </div>

                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)]">
                    <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Expected Savings</span>
                    <span className="text-base font-bold font-mono text-emerald-400">
                      {activePlan.totalExpectedSavings != null
                        ? formatPrice(getDisplayPrice(activePlan.totalExpectedSavings, currency), currency)
                        : 'Unavailable'}
                    </span>
                  </div>

                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)]">
                    <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Budget Buffer</span>
                    <span className={`text-base font-bold font-mono ${budgetLimit <= 0 ? 'text-[var(--color-muted-foreground)]' : remainingBudget >= 0 ? 'text-emerald-400' : 'text-rose-400'}`}>
                      {budgetLimit <= 0
                        ? 'N/A'
                        : remainingBudget >= 0
                        ? `+${formatPrice(remainingBudget, currency)}`
                        : `-${formatPrice(Math.abs(remainingBudget), currency)}`}
                    </span>
                  </div>
                </div>

                {budgetLimit > 0 && (
                  <div className="space-y-1.5">
                    <div className="flex justify-between text-xs font-mono text-[var(--color-muted-foreground)]">
                      <span>Budget Allocation</span>
                      <span className={isOverBudget ? 'text-rose-400 font-bold' : 'text-cyan-300'}>
                        {(budgetRatio * 100).toFixed(0)}%
                      </span>
                    </div>
                    <div className="h-2 w-full bg-[var(--surface-primary)] rounded-full overflow-hidden border border-[var(--border-subtle)]">
                      <div
                        className={`h-full transition-all duration-500 rounded-full ${
                          isOverBudget
                            ? 'bg-gradient-to-r from-amber-500 to-rose-500'
                            : 'bg-gradient-to-r from-cyan-500 to-indigo-500'
                        }`}
                        style={{ width: `${Math.min(budgetRatio * 100, 100)}%` }}
                      />
                    </div>
                  </div>
                )}
              </GlassPanel>

              {/* Items Shortlist Section */}
              <div className="flex flex-col gap-4">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <ShoppingBag className="w-4 h-4 text-cyan-400" />
                    <h3 className="text-base font-bold text-[var(--color-foreground)] tracking-tight">
                      Shortlisted Items ({activePlan.items.length})
                    </h3>
                  </div>

                  {planAllowsMutations && (
                    <button
                      type="button"
                      onClick={() => setIsAddItemModalOpen(true)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-bold bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 hover:bg-cyan-500/30 transition-all cursor-pointer"
                    >
                      <Plus className="w-3.5 h-3.5" />
                      <span>Add Item</span>
                    </button>
                  )}
                </div>

                {activePlan.items.length === 0 ? (
                  <div className="p-8 border border-dashed border-[var(--border-subtle)] rounded-2xl bg-[var(--surface-muted)]/40 text-center space-y-2">
                    <p className="text-xs text-[var(--color-muted-foreground)]">No items added to this shortlist yet.</p>
                    {planAllowsMutations && (
                      <button
                        type="button"
                        onClick={() => setIsAddItemModalOpen(true)}
                        className="text-xs font-bold text-cyan-400 hover:text-cyan-300 transition-colors cursor-pointer"
                      >
                        + Add the first item
                      </button>
                    )}
                  </div>
                ) : (
                  <div className="flex flex-col gap-3">
                    {activePlan.items.map((item) => {
                      const itemCurr = item.snapshotCurrentPrice != null ? getDisplayPrice(item.snapshotCurrentPrice, currency) : null;
                      const itemTgt = item.targetPrice != null ? getDisplayPrice(item.targetPrice, currency) : null;
                      const isTargetMet = itemCurr !== null && itemTgt !== null && itemCurr <= itemTgt;
                      const isTerminalItem = item.status === 'PURCHASED' || item.status === 'REMOVED';

                      return (
                        <div
                          key={item.id}
                          className="p-4 rounded-2xl bg-[var(--surface-muted)]/50 border border-[var(--border-subtle)] hover:border-cyan-500/30 transition-all flex flex-col sm:flex-row sm:items-center justify-between gap-4"
                        >
                          <div className="space-y-1 max-w-md">
                            <div className="flex items-center gap-2 flex-wrap">
                              {renderItemStatusBadge(item.status)}
                              <span className="text-[10px] font-mono text-[var(--color-muted-foreground)]">
                                {`Qty ${item.quantity}`}
                              </span>
                              {item.timingSignal && (
                                <span className="px-2 py-0.5 rounded-full text-[9px] font-mono bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">
                                  {item.timingSignal}
                                </span>
                              )}
                              {isTargetMet && (
                                <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/40">
                                  Target Price Met!
                                </span>
                              )}
                            </div>

                            <h4 className="text-sm font-bold text-[var(--color-foreground)]">
                              {item.productName}
                            </h4>
                          </div>

                          <div className="flex items-center gap-4 self-end sm:self-auto flex-wrap">
                            <div className="text-right">
                              <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] block">
                                {itemTgt !== null ? `Target: ${formatPrice(itemTgt, currency)}` : 'Target unassigned'}
                              </span>
                              <span className="text-sm font-bold font-mono text-cyan-300 block">
                                {itemCurr !== null ? formatPrice(itemCurr, currency) : 'Price N/A'}
                              </span>
                            </div>

                            {planAllowsMutations && !isTerminalItem && (
                              <div className="flex items-center gap-1.5">
                                {item.status === 'BUY_NOW_RECOMMENDED' && (
                                  <button
                                    type="button"
                                    onClick={() => handleMarkItemPurchased(item.id)}
                                    className="px-2.5 py-1 text-[11px] font-bold rounded-lg bg-teal-500/15 text-teal-300 border border-teal-500/30 hover:bg-teal-500/25 transition-all cursor-pointer"
                                    title="Mark Purchased"
                                  >
                                    Mark Purchased
                                  </button>
                                )}
                                <button
                                  type="button"
                                  onClick={() => handleRemoveItem(item.id)}
                                  className="p-1.5 text-zinc-500 hover:text-rose-400 transition-colors cursor-pointer"
                                  title="Remove item from shortlist"
                                  aria-label="Remove item"
                                >
                                  <X className="w-3.5 h-3.5" />
                                </button>
                              </div>
                            )}
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>
            </div>
          )}
        </div>
      )}

      {/* Modal: Create Plan */}
      {isCreateModalOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="create-plan-modal-title"
          onKeyDown={(e) => {
            if (e.key === 'Escape') {
              setIsCreateModalOpen(false);
            }
          }}
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm"
        >
          <div className="w-full max-w-md rounded-2xl bg-[var(--surface-primary)] border border-cyan-500/30 p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-3">
              <h3 id="create-plan-modal-title" className="text-base font-bold text-[var(--color-foreground)] flex items-center gap-2">
                <Target className="w-4 h-4 text-cyan-400" />
                Create New Shopping Plan
              </h3>
              <button
                type="button"
                onClick={() => setIsCreateModalOpen(false)}
                className="text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]"
                aria-label="Close modal"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {actionError && (
              <div role="alert" aria-live="polite" className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-300">
                {actionError}
              </div>
            )}

            <form onSubmit={handleCreatePlan} className="space-y-4">
              <div>
                <label htmlFor="plan-name-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Plan Name
                </label>
                <input
                  id="plan-name-input"
                  type="text"
                  required
                  placeholder="e.g. Studio Sound Setup"
                  value={newPlanName}
                  onChange={(e) => setNewPlanName(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                />
              </div>

              <div>
                <label htmlFor="plan-description-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Description (Optional)
                </label>
                <textarea
                  id="plan-description-input"
                  rows={2}
                  placeholder="Optional notes about this shopping plan"
                  value={newPlanDescription}
                  onChange={(e) => setNewPlanDescription(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-xs text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500 resize-none"
                />
              </div>

              <div>
                <label htmlFor="plan-budget-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  {`Budget Limit (${currency})`}
                </label>
                <input
                  id="plan-budget-input"
                  type="number"
                  min="0.01"
                  step="0.01"
                  value={newPlanBudget}
                  onChange={(e) => setNewPlanBudget(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                />
              </div>

              <div className="flex justify-end gap-2.5 pt-3 border-t border-[var(--border-subtle)]">
                <button
                  type="button"
                  onClick={() => setIsCreateModalOpen(false)}
                  className="px-4 py-2 rounded-xl text-xs font-semibold text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 rounded-xl text-xs font-bold bg-cyan-500 hover:bg-cyan-400 text-black shadow-glow-cyan/20 cursor-pointer"
                >
                  Create Plan
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal: Add Item to Shortlist */}
      {isAddItemModalOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="add-item-modal-title"
          onKeyDown={(e) => {
            if (e.key === 'Escape') {
              setIsAddItemModalOpen(false);
            }
          }}
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm"
        >
          <div className="w-full max-w-md rounded-2xl bg-[var(--surface-primary)] border border-cyan-500/30 p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-3">
              <h3 id="add-item-modal-title" className="text-base font-bold text-[var(--color-foreground)] flex items-center gap-2">
                <ShoppingBag className="w-4 h-4 text-cyan-400" />
                Add Shortlist Item
              </h3>
              <button
                type="button"
                onClick={() => setIsAddItemModalOpen(false)}
                className="text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]"
                aria-label="Close modal"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {actionError && (
              <div role="alert" aria-live="polite" className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-300">
                {actionError}
              </div>
            )}

            <form onSubmit={handleAddItem} className="space-y-4">
              <div>
                <label htmlFor="item-product-id-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Product ID (UUID)
                </label>
                <input
                  id="item-product-id-input"
                  type="text"
                  required
                  placeholder="e.g. 7c9e6679-7425-40de-944b-e07fc1f90ae7"
                  value={newItemProductId}
                  onChange={(e) => setNewItemProductId(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="item-quantity-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    Quantity
                  </label>
                  <input
                    id="item-quantity-input"
                    type="number"
                    min="1"
                    step="1"
                    required
                    value={newItemQuantity}
                    onChange={(e) => setNewItemQuantity(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  />
                </div>

                <div>
                  <label htmlFor="item-target-price-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    {`Target Price (${currency}, Optional)`}
                  </label>
                  <input
                    id="item-target-price-input"
                    type="number"
                    step="0.01"
                    min="0.01"
                    placeholder="e.g. 300.00"
                    value={newItemTargetPrice}
                    onChange={(e) => setNewItemTargetPrice(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  />
                </div>
              </div>

              <div className="flex justify-end gap-2.5 pt-3 border-t border-[var(--border-subtle)]">
                <button
                  type="button"
                  onClick={() => setIsAddItemModalOpen(false)}
                  className="px-4 py-2 rounded-xl text-xs font-semibold text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 rounded-xl text-xs font-bold bg-cyan-500 hover:bg-cyan-400 text-black shadow-glow-cyan/20 cursor-pointer"
                >
                  Add to Shortlist
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Modal: Edit Budget */}
      {isEditBudgetModalOpen && activePlan && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm">
          <div className="w-full max-w-sm rounded-2xl bg-[var(--surface-primary)] border border-cyan-500/30 p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-3">
              <h3 className="text-base font-bold text-[var(--color-foreground)] flex items-center gap-2">
                <Target className="w-4 h-4 text-cyan-400" />
                Update Budget Limit
              </h3>
              <button
                type="button"
                onClick={() => setIsEditBudgetModalOpen(false)}
                className="text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]"
                aria-label="Close modal"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {actionError && (
              <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-300">
                {actionError}
              </div>
            )}

            <form onSubmit={handleUpdateBudget} className="space-y-4">
              <div>
                <label htmlFor="edit-budget-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  {`New Budget Limit (${currency})`}
                </label>
                <input
                  id="edit-budget-input"
                  type="number"
                  min="0.01"
                  step="0.01"
                  required
                  value={editBudgetAmount}
                  onChange={(e) => setEditBudgetAmount(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                />
              </div>

              <div className="flex justify-end gap-2.5 pt-3 border-t border-[var(--border-subtle)]">
                <button
                  type="button"
                  onClick={() => setIsEditBudgetModalOpen(false)}
                  className="px-4 py-2 rounded-xl text-xs font-semibold text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 rounded-xl text-xs font-bold bg-cyan-500 hover:bg-cyan-400 text-black shadow-glow-cyan/20 cursor-pointer"
                >
                  Update Budget
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};

export default ShoppingPlansPage;
