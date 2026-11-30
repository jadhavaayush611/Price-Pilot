import React, { useState, useEffect, useMemo } from 'react';
import { GlassPanel } from '../components/common/GlassPanel';
import {
  ClipboardList,
  Plus,
  Calendar,
  ShoppingBag,
  Trash2,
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

  // Form states for new plan
  const [newPlanTitle, setNewPlanTitle] = useState('');
  const [newPlanCategory, setNewPlanCategory] = useState('Electronics');
  const [newPlanBudget, setNewPlanBudget] = useState('1000');
  const [newPlanDeadline, setNewPlanDeadline] = useState('');

  // Form state for editing budget
  const [editBudgetAmount, setEditBudgetAmount] = useState('');

  // Form states for new item
  const [newItemName, setNewItemName] = useState('');
  const [newItemBrand, setNewItemBrand] = useState('');
  const [newItemTargetPrice, setNewItemTargetPrice] = useState('');
  const [newItemCurrentPrice, setNewItemCurrentPrice] = useState('');
  const [newItemPriority, setNewItemPriority] = useState<'LOW' | 'MEDIUM' | 'HIGH'>('MEDIUM');
  const [newItemNotes, setNewItemNotes] = useState('');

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

  // Explicit opt-in handler for offline demo sandbox
  const handleEnterDemoSandbox = () => {
    setIsDemoSandbox(true);
    const demoPlans = demoShoppingPlansStore.init();
    setPlans(demoPlans);
    if (demoPlans.length > 0) {
      setSelectedPlanId(demoPlans[0].id);
    }
  };

  // Filtered plans
  const filteredPlans = useMemo(() => {
    if (statusFilter === 'ALL') return plans;
    return plans.filter(p => p.status === statusFilter);
  }, [plans, statusFilter]);

  // Currently active selected plan
  const activePlan = useMemo(() => {
    return plans.find(p => p.id === selectedPlanId) || filteredPlans[0] || null;
  }, [plans, selectedPlanId, filteredPlans]);

  // Handler: Create Plan
  const handleCreatePlan = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newPlanTitle.trim()) {
      setActionError('Plan title is required');
      return;
    }
    const budgetNum = parseFloat(newPlanBudget);
    if (!Number.isFinite(budgetNum) || budgetNum <= 0) {
      setActionError('Valid positive budget is required');
      return;
    }

    // Currency normalization: convert user-entered ceiling budget from active display currency into base USD
    const maxBudgetInUsd = convertToUsd(budgetNum, currency);

    try {
      const payload: CreateShoppingPlanDTO = {
        title: newPlanTitle.trim(),
        category: newPlanCategory.trim(),
        maxBudget: Number(maxBudgetInUsd.toFixed(2)),
        targetDeadline: newPlanDeadline || undefined,
        currency: 'USD',
      };

      let created: ShoppingPlan;
      if (isDemoSandbox) {
        created = demoShoppingPlansStore.createPlan(payload);
      } else {
        created = await apiService.createShoppingPlan(payload);
      }

      setPlans(prev => [created, ...prev]);
      setSelectedPlanId(created.id);
      setIsCreateModalOpen(false);
      setNewPlanTitle('');
      setNewPlanBudget('1000');
      setNewPlanDeadline('');
      setActionError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      setActionError(errorObj.message || 'Server rejected plan creation. Persistence not confirmed.');
    }
  };

  // Handler: Update Plan Status
  const handleUpdatePlanStatus = async (planId: string, nextStatus: ShoppingPlanStatus) => {
    try {
      let updated: ShoppingPlan;
      if (isDemoSandbox) {
        updated = demoShoppingPlansStore.updatePlan(planId, { status: nextStatus });
      } else {
        updated = await apiService.updateShoppingPlan(planId, { status: nextStatus });
      }
      setPlans(prev => prev.map(p => p.id === planId ? updated : p));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      console.error('Failed to update plan status:', err);
      setMutationError(errorObj.message || 'Server rejected plan status update. Previous state preserved.');
    }
  };

  // Handler: Update Plan Budget
  const handleUpdateBudget = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activePlan) return;
    const budgetNum = parseFloat(editBudgetAmount);
    if (!Number.isFinite(budgetNum) || budgetNum <= 0) {
      setActionError('Valid positive budget is required');
      return;
    }
    const maxBudgetInUsd = convertToUsd(budgetNum, currency);
    try {
      let updated: ShoppingPlan;
      if (isDemoSandbox) {
        updated = demoShoppingPlansStore.updatePlan(activePlan.id, { maxBudget: Number(maxBudgetInUsd.toFixed(2)) });
      } else {
        updated = await apiService.updateShoppingPlan(activePlan.id, { maxBudget: Number(maxBudgetInUsd.toFixed(2)) });
      }
      setPlans(prev => prev.map(p => p.id === activePlan.id ? updated : p));
      setIsEditBudgetModalOpen(false);
      setMutationError(null);
      setActionError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      setActionError(errorObj.message || 'Server rejected plan budget update. Previous budget preserved.');
    }
  };

  // Handler: Delete Plan
  const handleDeletePlan = async (planId: string) => {
    if (!window.confirm('Are you sure you want to delete this shopping plan?')) return;
    try {
      if (isDemoSandbox) {
        demoShoppingPlansStore.deletePlan(planId);
      } else {
        await apiService.deleteShoppingPlan(planId);
      }
      setPlans(prev => prev.filter(p => p.id !== planId));
      if (selectedPlanId === planId) {
        setSelectedPlanId(null);
      }
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      console.error('Failed to delete plan:', err);
      setMutationError(errorObj.message || 'Server rejected plan deletion. Previous state preserved.');
    }
  };

  // Handler: Add Item to Plan
  const handleAddItem = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activePlan) return;
    if (!newItemName.trim()) {
      setActionError('Item name is required');
      return;
    }

    try {
      const targetP = parseFloat(newItemTargetPrice);
      const currentP = parseFloat(newItemCurrentPrice);

      // Currency normalization: normalize target & current prices to base USD
      const targetPriceInUsd = Number.isFinite(targetP) && targetP > 0
        ? Number(convertToUsd(targetP, currency).toFixed(2))
        : undefined;
      const currentPriceInUsd = Number.isFinite(currentP) && currentP > 0
        ? Number(convertToUsd(currentP, currency).toFixed(2))
        : undefined;

      const itemDTO: CreateShoppingPlanItemDTO = {
        productName: newItemName.trim(),
        brand: newItemBrand.trim() || undefined,
        targetPrice: targetPriceInUsd,
        currentPrice: currentPriceInUsd,
        priority: newItemPriority,
        notes: newItemNotes.trim() || undefined,
        status: 'CONSIDERING',
      };

      let newItem;
      if (isDemoSandbox) {
        newItem = demoShoppingPlansStore.addItem(activePlan.id, itemDTO);
      } else {
        newItem = await apiService.addShoppingPlanItem(activePlan.id, itemDTO);
      }

      setPlans(prev => prev.map(p => {
        if (p.id !== activePlan.id) return p;
        const updatedItems = [...p.items, newItem];
        const newSpend = updatedItems.reduce((acc, it) => acc + (it.currentPrice || it.targetPrice || 0), 0);
        return {
          ...p,
          items: updatedItems,
          totalEstimatedSpend: newSpend,
        };
      }));

      setIsAddItemModalOpen(false);
      setNewItemName('');
      setNewItemBrand('');
      setNewItemTargetPrice('');
      setNewItemCurrentPrice('');
      setNewItemNotes('');
      setActionError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      setActionError(errorObj.message || 'Failed to add item. Server persistence not confirmed.');
    }
  };

  // Handler: Update Item Status
  const handleUpdateItemStatus = async (itemId: string, nextStatus: ShoppingPlanItemStatus) => {
    if (!activePlan) return;
    try {
      let updatedItem;
      if (isDemoSandbox) {
        updatedItem = demoShoppingPlansStore.updateItem(activePlan.id, itemId, { status: nextStatus });
      } else {
        updatedItem = await apiService.updateShoppingPlanItem(activePlan.id, itemId, { status: nextStatus });
      }

      setPlans(prev => prev.map(p => {
        if (p.id !== activePlan.id) return p;
        return {
          ...p,
          items: p.items.map(it => it.id === itemId ? updatedItem : it),
        };
      }));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      console.error('Failed to update item status:', err);
      setMutationError(errorObj.message || 'Server rejected item status update. Previous state preserved.');
    }
  };

  // Handler: Remove Item
  const handleRemoveItem = async (itemId: string) => {
    if (!activePlan) return;
    try {
      if (isDemoSandbox) {
        demoShoppingPlansStore.removeItem(activePlan.id, itemId);
      } else {
        await apiService.removeShoppingPlanItem(activePlan.id, itemId);
      }

      setPlans(prev => prev.map(p => {
        if (p.id !== activePlan.id) return p;
        const updatedItems = p.items.filter(it => it.id !== itemId);
        const newSpend = updatedItems.reduce((acc, it) => acc + (it.currentPrice || it.targetPrice || 0), 0);
        return {
          ...p,
          items: updatedItems,
          totalEstimatedSpend: newSpend,
        };
      }));
      setMutationError(null);
    } catch (err: unknown) {
      const errorObj = err as { message?: string };
      console.error('Failed to remove item:', err);
      setMutationError(errorObj.message || 'Server rejected item removal. Previous state preserved.');
    }
  };

  // Helpers: Status Badge Renderers
  const renderPlanStatusBadge = (status: ShoppingPlanStatus) => {
    switch (status) {
      case 'ACTIVE':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-indigo-500/15 text-indigo-300 border border-indigo-500/30">Active</span>;
      case 'PLANNING':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">Planning</span>;
      case 'COMPLETED':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">Completed</span>;
      case 'ARCHIVED':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-zinc-500/15 text-zinc-300 border border-zinc-500/30">Archived</span>;
      case 'CANCELLED':
        return <span className="px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold bg-rose-500/15 text-rose-300 border border-rose-500/30">Cancelled</span>;
    }
  };

  const renderItemStatusBadge = (status: ShoppingPlanItemStatus) => {
    switch (status) {
      case 'READY_TO_BUY':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 animate-pulse">Ready to Buy</span>;
      case 'WAITING_FOR_SIGNAL':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">Waiting for Signal</span>;
      case 'CONSIDERING':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">Considering</span>;
      case 'PURCHASED':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-teal-500/15 text-teal-300 border border-teal-500/30">Purchased</span>;
      case 'REJECTED':
        return <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-zinc-700/30 text-zinc-400 border border-zinc-700/50">Discarded</span>;
    }
  };

  // Spend and Budget calculations (canonically stored in base USD and converted for display)
  const totalSpend = activePlan ? getDisplayPrice(activePlan.totalEstimatedSpend || 0, currency) : 0;
  const maxBudget = activePlan ? getDisplayPrice(activePlan.maxBudget, currency) : 0;
  const budgetRatio = maxBudget > 0 ? Math.min(totalSpend / maxBudget, 1.5) : 0;
  const isOverBudget = maxBudget > 0 && totalSpend > maxBudget;
  const remainingBudget = maxBudget - totalSpend;

  return (
    <div className="flex flex-col gap-8 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-8 w-full">
      {/* Top Banner / Hero */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--glass-border)] pb-6">
        <div>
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
                Strategic purchase orchestration, algorithmic signals, and multi-item budget planning.
              </p>
            </div>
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

      {/* Explicit Demo Sandbox Warning Banner */}
      {isDemoSandbox && (
        <div className="p-4 rounded-2xl bg-amber-500/10 border border-amber-500/30 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs text-amber-300">
          <div className="flex items-center gap-2.5">
            <AlertTriangle className="w-5 h-5 text-amber-400 shrink-0" />
            <span>
              <strong>Demo Sandbox Mode (Local Only):</strong> The backend service is currently offline. All plans and edits are stored temporarily in browser memory and are <strong>NOT</strong> saved to your PricePilot account.
            </span>
          </div>
          <span className="font-mono text-[10px] uppercase font-bold shrink-0">
            {SIMULATED_DATA_WATERMARK}
          </span>
        </div>
      )}

      {/* Main Content Layout */}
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
            <h3 className="text-lg font-bold text-[var(--color-foreground)]">
              Shopping Plans Service Unavailable
            </h3>
            <p className="text-xs sm:text-sm text-[var(--color-muted-foreground)] leading-relaxed">
              The backend shopping plans service (/api/v1/shopping-plans) is not yet active on the server.
              Server persistence and synchronization cannot be confirmed at this time.
            </p>
            {backendErrorMessage && (
              <span className="font-mono text-[11px] text-amber-400/80 bg-amber-500/5 px-3 py-1 rounded-lg border border-amber-500/20">
                {backendErrorMessage}
              </span>
            )}
            <div className="flex items-center gap-3 pt-2">
              <button
                type="button"
                onClick={handleEnterDemoSandbox}
                className="px-4 py-2 rounded-xl text-xs font-bold bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 hover:bg-cyan-500/30 transition-all cursor-pointer"
              >
                Explore Offline Demo Sandbox
              </button>
            </div>
          </div>
        </GlassPanel>
      ) : plans.length === 0 ? (
        <GlassPanel variant="default" className="p-12 text-center border-dashed border-[var(--border-subtle)]">
          <div className="max-w-md mx-auto flex flex-col items-center gap-4">
            <div className="p-4 rounded-full bg-cyan-500/10 border border-cyan-500/30 text-cyan-400">
              <ClipboardList className="w-8 h-8" />
            </div>
            <h3 className="text-base font-bold text-[var(--color-foreground)]">No Shopping Plans Yet</h3>
            <p className="text-xs text-[var(--color-muted-foreground)] leading-relaxed">
              Create a target shopping plan with a spending ceiling and deadline. Add products to receive timing signals when prices dip into your buy zone.
            </p>
            <button
              type="button"
              onClick={() => setIsCreateModalOpen(true)}
              className="mt-2 inline-flex items-center gap-2 px-4 py-2 rounded-xl text-xs font-bold bg-cyan-500 hover:bg-cyan-400 text-black shadow-glow-cyan/30 transition-all cursor-pointer"
            >
              <Plus className="w-4 h-4" />
              <span>Create First Plan</span>
            </button>
          </div>
        </GlassPanel>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
          {/* Left Column: Plans List & Filters (4 cols) */}
          <div className="lg:col-span-4 flex flex-col gap-4">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold uppercase tracking-wider text-[var(--color-muted-foreground)] font-mono">
                Your Plans ({filteredPlans.length})
              </h2>

              {/* Status filter dropdown */}
              <select
                aria-label="Filter plans by status"
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value as ShoppingPlanStatus | 'ALL')}
                className="bg-[var(--surface-muted)] border border-[var(--border-subtle)] rounded-lg text-[11px] font-mono px-2.5 py-1 text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
              >
                <option value="ALL">All Statuses</option>
                <option value="ACTIVE">Active</option>
                <option value="PLANNING">Planning</option>
                <option value="COMPLETED">Completed</option>
                <option value="CANCELLED">Cancelled</option>
                <option value="ARCHIVED">Archived</option>
              </select>
            </div>

            <div className="flex flex-col gap-3">
              {filteredPlans.map((plan) => {
                const isSelected = plan.id === activePlan?.id;
                const planSpend = getDisplayPrice(plan.totalEstimatedSpend || 0, currency);
                const planBudget = getDisplayPrice(plan.maxBudget, currency);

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
                        {plan.category}
                      </span>
                      {renderPlanStatusBadge(plan.status)}
                    </div>

                    <h3 className="text-sm font-bold text-[var(--color-foreground)] tracking-tight line-clamp-1 mb-2">
                      {plan.title}
                    </h3>

                    <div className="flex items-center justify-between text-xs font-mono pt-2 border-t border-[var(--border-subtle)]/50">
                      <span className="text-[var(--color-muted-foreground)]">
                        {plan.items.length} {plan.items.length === 1 ? 'item' : 'items'}
                      </span>
                      <span className="font-bold text-cyan-300">
                        {formatPrice(planSpend, currency)} / {formatPrice(planBudget, currency)}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Right Column: Active Plan Detail & Shortlist (8 cols) */}
          {activePlan && (
            <div className="lg:col-span-8 flex flex-col gap-6">
              {/* Mutation Error Notification Banner */}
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

              {/* Plan Overview Glass Card */}
              <GlassPanel variant="glow-indigo" className="p-6 flex flex-col gap-5 border border-indigo-500/20">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
                  <div>
                    <div className="flex items-center gap-2 mb-1">
                      <span className="text-xs font-mono uppercase text-indigo-400">{activePlan.category}</span>
                      <span>&bull;</span>
                      {renderPlanStatusBadge(activePlan.status)}
                    </div>
                    <h2 className="text-xl font-bold text-[var(--color-foreground)] tracking-tight">
                      {activePlan.title}
                    </h2>
                  </div>

                  <div className="flex items-center gap-2 self-start sm:self-auto flex-wrap">
                    {/* Status Actions */}
                    {activePlan.status === 'PLANNING' && (
                      <button
                        type="button"
                        onClick={() => handleUpdatePlanStatus(activePlan.id, 'ACTIVE')}
                        className="px-3 py-1.5 text-xs font-bold rounded-xl bg-indigo-500/20 text-indigo-300 border border-indigo-500/40 hover:bg-indigo-500/30 transition-all cursor-pointer"
                      >
                        Activate Plan
                      </button>
                    )}
                    {activePlan.status === 'ACTIVE' && (
                      <button
                        type="button"
                        onClick={() => handleUpdatePlanStatus(activePlan.id, 'COMPLETED')}
                        className="px-3 py-1.5 text-xs font-bold rounded-xl bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 hover:bg-emerald-500/30 transition-all cursor-pointer"
                      >
                        Mark Completed
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => handleDeletePlan(activePlan.id)}
                      className="p-2 text-xs rounded-xl bg-rose-500/10 text-rose-400 border border-rose-500/30 hover:bg-rose-500/20 transition-all cursor-pointer"
                      title="Delete Plan"
                      aria-label="Delete Plan"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                </div>

                {/* Plan Metrics Grid */}
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)]">
                    <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Estimated Spend</span>
                    <span className={`text-base font-bold font-mono ${isOverBudget ? 'text-rose-400' : 'text-cyan-300'}`}>
                      {formatPrice(totalSpend, currency)}
                    </span>
                  </div>

                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)] flex flex-col justify-between">
                    <div>
                      <div className="flex items-center justify-between">
                        <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Ceiling Budget</span>
                        <button
                          type="button"
                          onClick={() => {
                            setEditBudgetAmount(getDisplayPrice(activePlan.maxBudget, currency).toString());
                            setActionError(null);
                            setIsEditBudgetModalOpen(true);
                          }}
                          className="text-[10px] font-mono text-cyan-400 hover:text-cyan-300 underline cursor-pointer"
                          title="Edit Ceiling Budget"
                        >
                          Edit
                        </button>
                      </div>
                      <span className="text-base font-bold font-mono text-[var(--color-foreground)]">
                        {formatPrice(maxBudget, currency)}
                      </span>
                    </div>
                  </div>

                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)]">
                    <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Buffer / Remaining</span>
                    <span className={`text-base font-bold font-mono ${remainingBudget >= 0 ? 'text-emerald-400' : 'text-rose-400'}`}>
                      {remainingBudget >= 0 ? `+${formatPrice(remainingBudget, currency)}` : `-${formatPrice(Math.abs(remainingBudget), currency)}`}
                    </span>
                  </div>

                  <div className="p-3 rounded-xl bg-[var(--surface-muted)]/70 border border-[var(--border-subtle)]">
                    <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase block">Target Deadline</span>
                    <span className="text-xs font-bold font-mono text-purple-300 flex items-center gap-1 mt-1">
                      <Calendar className="w-3.5 h-3.5" />
                      {activePlan.targetDeadline || 'Flexible'}
                    </span>
                  </div>
                </div>

                {/* Budget Progress Bar */}
                <div className="space-y-1.5">
                  <div className="flex justify-between text-xs font-mono text-[var(--color-muted-foreground)]">
                    <span>Budget Allocation</span>
                    <span className={isOverBudget ? 'text-rose-400 font-bold' : 'text-cyan-300'}>
                      {((budgetRatio) * 100).toFixed(0)}%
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

                  <button
                    type="button"
                    onClick={() => setIsAddItemModalOpen(true)}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-bold bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 hover:bg-cyan-500/30 transition-all cursor-pointer"
                  >
                    <Plus className="w-3.5 h-3.5" />
                    <span>Add Item</span>
                  </button>
                </div>

                {/* Items List */}
                {activePlan.items.length === 0 ? (
                  <div className="p-8 border border-dashed border-[var(--border-subtle)] rounded-2xl bg-[var(--surface-muted)]/40 text-center space-y-2">
                    <p className="text-xs text-[var(--color-muted-foreground)]">No items added to this shortlist yet.</p>
                    <button
                      type="button"
                      onClick={() => setIsAddItemModalOpen(true)}
                      className="text-xs font-bold text-cyan-400 hover:text-cyan-300 transition-colors"
                    >
                      + Add the first item
                    </button>
                  </div>
                ) : (
                  <div className="flex flex-col gap-3">
                    {activePlan.items.map((item) => {
                      const itemCurr = item.currentPrice ? getDisplayPrice(item.currentPrice, currency) : null;
                      const itemTgt = item.targetPrice ? getDisplayPrice(item.targetPrice, currency) : null;
                      const isTargetMet = itemCurr !== null && itemTgt !== null && itemCurr <= itemTgt;

                      return (
                        <div
                          key={item.id}
                          className="p-4 rounded-2xl bg-[var(--surface-muted)]/50 border border-[var(--border-subtle)] hover:border-cyan-500/30 transition-all flex flex-col sm:flex-row sm:items-center justify-between gap-4"
                        >
                          <div className="space-y-1 max-w-md">
                            <div className="flex items-center gap-2 flex-wrap">
                              {item.brand && (
                                <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] uppercase">
                                  {item.brand}
                                </span>
                              )}
                              {renderItemStatusBadge(item.status)}
                              {isTargetMet && (
                                <span className="px-2 py-0.5 rounded-full text-[9px] font-mono font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/40">
                                  Target Price Met!
                                </span>
                              )}
                            </div>

                            <h4 className="text-sm font-bold text-[var(--color-foreground)]">
                              {item.productName}
                            </h4>

                            {item.notes && (
                              <p className="text-xs text-[var(--color-muted-foreground)] italic line-clamp-1">
                                &ldquo;{item.notes}&rdquo;
                              </p>
                            )}
                          </div>

                          {/* Right: Prices & Actions */}
                          <div className="flex items-center gap-4 self-end sm:self-auto flex-wrap">
                            <div className="text-right">
                              <span className="text-[10px] font-mono text-[var(--color-muted-foreground)] block">
                                {itemTgt ? `Target: ${formatPrice(itemTgt, currency)}` : 'Target unassigned'}
                              </span>
                              <span className="text-sm font-bold font-mono text-cyan-300 block">
                                {itemCurr ? formatPrice(itemCurr, currency) : 'Price N/A'}
                              </span>
                            </div>

                            {/* Status Quick Transitions */}
                            <div className="flex items-center gap-1.5">
                              {item.status !== 'READY_TO_BUY' && item.status !== 'PURCHASED' && (
                                <button
                                  type="button"
                                  onClick={() => handleUpdateItemStatus(item.id, 'READY_TO_BUY')}
                                  className="px-2.5 py-1 text-[11px] font-bold rounded-lg bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 hover:bg-emerald-500/25 transition-all cursor-pointer"
                                  title="Mark Ready to Buy"
                                >
                                  Ready
                                </button>
                              )}
                              {item.status !== 'PURCHASED' && (
                                <button
                                  type="button"
                                  onClick={() => handleUpdateItemStatus(item.id, 'PURCHASED')}
                                  className="px-2.5 py-1 text-[11px] font-bold rounded-lg bg-teal-500/15 text-teal-300 border border-teal-500/30 hover:bg-teal-500/25 transition-all cursor-pointer"
                                  title="Mark Purchased"
                                >
                                  Bought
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

      {/* Modal: Create Plan Wizard */}
      {isCreateModalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-fade-in">
          <div className="w-full max-w-md rounded-2xl bg-[var(--surface-primary)] border border-cyan-500/30 p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-3">
              <h3 className="text-base font-bold text-[var(--color-foreground)] flex items-center gap-2">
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

            {isDemoSandbox && (
              <div className="p-2.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-[11px] text-amber-300 flex items-center gap-1.5">
                <AlertTriangle className="w-3.5 h-3.5 text-amber-400 shrink-0" />
                <span>Notice: Plan will be stored in local browser memory only (Demo Sandbox).</span>
              </div>
            )}

            {actionError && (
              <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-300">
                {actionError}
              </div>
            )}

            <form onSubmit={handleCreatePlan} className="space-y-4">
              <div>
                <label htmlFor="plan-title-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Plan Title
                </label>
                <input
                  id="plan-title-input"
                  type="text"
                  required
                  placeholder="e.g. Studio Sound & Streaming Setup"
                  value={newPlanTitle}
                  onChange={(e) => setNewPlanTitle(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="plan-category-select" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    Category
                  </label>
                  <select
                    id="plan-category-select"
                    value={newPlanCategory}
                    onChange={(e) => setNewPlanCategory(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  >
                    <option value="Electronics">Electronics</option>
                    <option value="Home & Office">Home &amp; Office</option>
                    <option value="Audio">Audio</option>
                    <option value="Photography">Photography</option>
                    <option value="Gaming">Gaming</option>
                    <option value="General">General</option>
                  </select>
                </div>

                <div>
                  <label htmlFor="plan-budget-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    {`Ceiling Budget (${currency})`}
                  </label>
                  <input
                    id="plan-budget-input"
                    type="number"
                    min="1"
                    step="1"
                    required
                    value={newPlanBudget}
                    onChange={(e) => setNewPlanBudget(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  />
                </div>
              </div>

              <div>
                <label htmlFor="plan-deadline-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Target Purchase Deadline (Optional)
                </label>
                <input
                  id="plan-deadline-input"
                  type="date"
                  value={newPlanDeadline}
                  onChange={(e) => setNewPlanDeadline(e.target.value)}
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
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-fade-in">
          <div className="w-full max-w-md rounded-2xl bg-[var(--surface-primary)] border border-cyan-500/30 p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-3">
              <h3 className="text-base font-bold text-[var(--color-foreground)] flex items-center gap-2">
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

            {isDemoSandbox && (
              <div className="p-2.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-[11px] text-amber-300 flex items-center gap-1.5">
                <AlertTriangle className="w-3.5 h-3.5 text-amber-400 shrink-0" />
                <span>Notice: Item will be stored in local browser memory only (Demo Sandbox).</span>
              </div>
            )}

            {actionError && (
              <div className="p-3 rounded-xl bg-rose-500/10 border border-rose-500/30 text-xs text-rose-300">
                {actionError}
              </div>
            )}

            <form onSubmit={handleAddItem} className="space-y-4">
              <div>
                <label htmlFor="item-name-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Product / Item Name
                </label>
                <input
                  id="item-name-input"
                  type="text"
                  required
                  placeholder="e.g. Sony WH-1000XM5 Headphones"
                  value={newItemName}
                  onChange={(e) => setNewItemName(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="item-brand-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    Brand (Optional)
                  </label>
                  <input
                    id="item-brand-input"
                    type="text"
                    placeholder="e.g. Sony"
                    value={newItemBrand}
                    onChange={(e) => setNewItemBrand(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  />
                </div>

                <div>
                  <label htmlFor="item-priority-select" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    Priority
                  </label>
                  <select
                    id="item-priority-select"
                    value={newItemPriority}
                    onChange={(e) => setNewItemPriority(e.target.value as 'LOW' | 'MEDIUM' | 'HIGH')}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  >
                    <option value="HIGH">High</option>
                    <option value="MEDIUM">Medium</option>
                    <option value="LOW">Low</option>
                  </select>
                </div>
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="item-target-price-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    {`Target Price (${currency})`}
                  </label>
                  <input
                    id="item-target-price-input"
                    type="number"
                    step="0.01"
                    min="0"
                    placeholder="e.g. 300"
                    value={newItemTargetPrice}
                    onChange={(e) => setNewItemTargetPrice(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  />
                </div>

                <div>
                  <label htmlFor="item-current-price-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                    {`Current Observed (${currency})`}
                  </label>
                  <input
                    id="item-current-price-input"
                    type="number"
                    step="0.01"
                    min="0"
                    placeholder="e.g. 348"
                    value={newItemCurrentPrice}
                    onChange={(e) => setNewItemCurrentPrice(e.target.value)}
                    className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-sm text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500"
                  />
                </div>
              </div>

              <div>
                <label htmlFor="item-notes-input" className="block text-xs font-mono uppercase text-[var(--color-muted-foreground)] mb-1">
                  Strategy Notes (Optional)
                </label>
                <textarea
                  id="item-notes-input"
                  rows={2}
                  placeholder="e.g. Awaiting seasonal holiday promotion drop; current trajectory suggests 10% dip in 14 days."
                  value={newItemNotes}
                  onChange={(e) => setNewItemNotes(e.target.value)}
                  className="w-full px-3.5 py-2 rounded-xl bg-[var(--surface-muted)] border border-[var(--border-subtle)] text-xs text-[var(--color-foreground)] focus:outline-none focus:border-cyan-500 resize-none"
                />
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
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm animate-fade-in">
          <div className="w-full max-w-sm rounded-2xl bg-[var(--surface-primary)] border border-cyan-500/30 p-6 shadow-2xl space-y-4">
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-3">
              <h3 className="text-base font-bold text-[var(--color-foreground)] flex items-center gap-2">
                <Target className="w-4 h-4 text-cyan-400" />
                Update Ceiling Budget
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
                  {`New Ceiling Budget (${currency})`}
                </label>
                <input
                  id="edit-budget-input"
                  type="number"
                  min="1"
                  step="1"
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
