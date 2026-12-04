import React from 'react';
import { useNavigate } from 'react-router-dom';
import type { ProductWithPrices } from '../types';
import { 
  ChevronLeft, 
  ChevronRight, 
  Inbox, 
  ArrowRight, 
  Heart, 
  TrendingDown, 
  Sparkles, 
  Award, 
  Tag, 
  CheckCircle,
  HelpCircle
} from 'lucide-react';
import { motion } from 'framer-motion';
import { formatPrice, getDisplayPrice, getSavedCurrency } from '../currency';
import { ProductImage } from './common/ProductImage';

interface SearchResultsProps {
  products: ProductWithPrices[];
  loading: boolean;
  page: number;
  totalPages: number;
  totalElements: number;
  onPageChange: (newPage: number) => void;
  savedProductIds?: string[];
  onToggleSave?: (productId: string) => void;
  isPersonalized?: boolean;
}

export const SearchResults: React.FC<SearchResultsProps> = React.memo(({
  products,
  loading,
  page,
  totalPages,
  totalElements,
  onPageChange,
  savedProductIds = [],
  onToggleSave,
  isPersonalized = false,
}) => {
  const navigate = useNavigate();
  const currency = getSavedCurrency();

  const containerVariants = {
    hidden: { opacity: 0 },
    show: {
      opacity: 1,
      transition: {
        staggerChildren: 0.06
      }
    }
  };

  const itemVariants = {
    hidden: { opacity: 0, y: 15 },
    show: { 
      opacity: 1, 
      y: 0,
      transition: {
        type: 'spring' as const,
        stiffness: 100,
        damping: 15
      }
    }
  };

  if (loading) {
    return (
      <div className="flex flex-col gap-6" aria-busy="true" aria-label="Loading search results">
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
          {[1, 2, 3, 4, 5, 6].map((n) => (
            <div
              key={n}
              className="h-[430px] rounded-2xl bg-[var(--surface-primary)] border border-[var(--border-subtle)] flex flex-col justify-between p-5 relative overflow-hidden shadow-glass"
            >
              <div className="absolute inset-0 bg-gradient-to-r from-transparent via-[var(--surface-accent)]/30 to-transparent -translate-x-full animate-shimmer" />
              <div>
                <div className="aspect-[4/3] rounded-xl bg-[var(--surface-accent)] border border-[var(--border-subtle)] mb-4 animate-pulse" />
                <div className="h-3 w-16 bg-[var(--surface-accent)] rounded mb-2.5 animate-pulse" />
                <div className="h-5 w-48 bg-[var(--surface-accent)] rounded mb-3.5 animate-pulse" />
                <div className="h-3.5 w-full bg-[var(--surface-accent)] rounded mb-2 animate-pulse" />
                <div className="h-3.5 w-3/4 bg-[var(--surface-accent)] rounded animate-pulse" />
              </div>
              <div className="h-11 w-full bg-[var(--surface-accent)] rounded-xl mt-4 animate-pulse" />
            </div>
          ))}
        </div>
      </div>
    );
  }

  if (products.length === 0) {
    return (
      <motion.div 
        initial={{ opacity: 0, scale: 0.98 }}
        animate={{ opacity: 1, scale: 1 }}
        className="flex flex-col items-center justify-center py-20 px-4 border border-[var(--border-subtle)] border-dashed rounded-2xl bg-[var(--glass-bg)] backdrop-blur-xl text-center shadow-glass"
      >
        <div className="h-14 w-14 rounded-2xl bg-[var(--surface-accent)] border border-[var(--border-subtle)] flex items-center justify-center mb-4 shadow-inner">
          <Inbox className="h-7 w-7 text-cyan-400" aria-hidden="true" />
        </div>
        <h2 className="text-[var(--color-foreground)] font-bold text-base mb-1">No products found</h2>
        <p className="text-xs text-[var(--color-muted-foreground)] max-w-xs leading-relaxed">
          We couldn't find any products matching your search criteria. Try adjusting your filters, budget, or spelling.
        </p>
      </motion.div>
    );
  }

  const renderBadge = (badge: string, index: number) => {
    switch (badge) {
      case 'Best Match':
        return (
          <span key={index} className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-violet-500/15 text-violet-300 border border-violet-500/30">
            <Award className="h-3 w-3 text-violet-400" aria-hidden="true" />
            Best Match
          </span>
        );
      case 'Lowest Historical Price':
        return (
          <span key={index} className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30">
            <TrendingDown className="h-3 w-3 text-emerald-400" aria-hidden="true" />
            Historical Low
          </span>
        );
      case 'Best Value':
      case 'Excellent Deal':
        return (
          <span key={index} className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-amber-500/15 text-amber-300 border border-amber-500/30">
            <Sparkles className="h-3 w-3 text-amber-400" aria-hidden="true" />
            Excellent Deal
          </span>
        );
      case 'Good Deal':
        return (
          <span key={index} className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-cyan-500/15 text-cyan-300 border border-cyan-500/30">
            <Tag className="h-3 w-3 text-cyan-400" aria-hidden="true" />
            Good Deal
          </span>
        );
      case 'In Stock':
        return (
          <span key={index} className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold bg-[var(--surface-accent)] text-[var(--color-foreground)] border border-[var(--border-subtle)]">
            <CheckCircle className="h-2.5 w-2.5 text-emerald-400" aria-hidden="true" />
            In Stock
          </span>
        );
      default:
        return (
          <span key={index} className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-medium bg-[var(--surface-accent)] text-[var(--color-foreground)] border border-[var(--border-subtle)]">
            {badge}
          </span>
        );
    }
  };

  return (
    <div className="flex flex-col gap-8">
      {/* Product Grid */}
      <motion.div 
        variants={containerVariants}
        initial="hidden"
        animate="show"
        className="grid grid-cols-1 md:grid-cols-2 gap-6"
      >
        {products.map((product) => {
          const maxDiscount = product.prices && product.prices.length > 0
            ? Math.max(...product.prices.map((p) => p.discountPercentage))
            : 0;
          const lowest = product.lowestPrice ?? product.currentBestPrice;
          const isSaved = savedProductIds.includes(product.id);
          const badges = product.discoveryBadges || [];
          const reasons = product.discoveryReasons || [];

          const isItemPersonalized = Boolean(
            isPersonalized && (
              Boolean(product.personalizedEvidence?.summary) || 
              (product.personalizedEvidence?.reasons && product.personalizedEvidence.reasons.length > 0) || 
              (product.personalizedScore !== undefined && product.personalizedScore > 0)
            )
          );

          return (
            <motion.article
              key={product.id}
              variants={itemVariants}
              whileHover={{ y: -4 }}
              className={`flex flex-col justify-between p-5 rounded-2xl bg-[var(--glass-bg)] border transition-all duration-300 group cursor-pointer shadow-glass backdrop-blur-xl ${
                isItemPersonalized
                  ? 'border-indigo-500/30 hover:border-indigo-400 hover:shadow-glow-indigo'
                  : 'border-[var(--glass-border)] hover:border-cyan-400/40 hover:shadow-glow-cyan'
              }`}
              onClick={() => navigate(`/product/${product.id}`)}
              aria-label={`Product: ${product.name}, price from ${lowest ? formatPrice(getDisplayPrice(lowest, currency), currency) : 'not listed'}`}
            >
              <div>
                {/* Image container */}
                <div className="aspect-[4/3] rounded-xl overflow-hidden bg-[var(--surface-accent)]/60 border border-[var(--border-subtle)] mb-4 relative shadow-inner">
                  <ProductImage
                    src={product.imageUrl}
                    alt={product.name}
                    category={product.category}
                    className="w-full h-full object-contain p-2 group-hover:scale-[1.03] transition-transform duration-500"
                    showFallbackText
                    fallbackText={product.brand}
                  />
                  {onToggleSave && (
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onToggleSave(product.id);
                      }}
                      className={`absolute top-3 left-3 p-2 rounded-xl backdrop-blur-md transition-all active:scale-95 shadow-md border ${
                        isSaved
                          ? 'bg-rose-500/20 border-rose-500/40 text-rose-400'
                          : 'bg-[var(--surface-primary)]/80 border-[var(--border-subtle)] text-[var(--color-muted-foreground)] hover:text-rose-400 hover:border-rose-400/30'
                      }`}
                      title={isSaved ? "Remove from Saved" : "Save Product"}
                      aria-label={isSaved ? `Remove ${product.name} from saved` : `Save ${product.name}`}
                    >
                      <Heart className={`h-4 w-4 ${isSaved ? 'fill-current text-rose-500' : ''}`} aria-hidden="true" />
                    </button>
                  )}
                  {maxDiscount > 0 && (
                    <span className="absolute top-3 right-3 px-2.5 py-1 rounded-lg bg-emerald-500/20 border border-emerald-500/40 backdrop-blur-md text-[10px] font-bold text-emerald-300 tracking-wider uppercase shadow-xs">
                      Save {maxDiscount.toFixed(0)}%
                    </span>
                  )}
                </div>

                {/* Discovery Badges & Personalized Badges */}
                <div className="flex flex-wrap items-center gap-1.5 mb-2.5">
                  {isItemPersonalized && (
                    <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-bold bg-indigo-500/20 text-indigo-300 border border-indigo-500/40 shadow-xs">
                      <Sparkles className="h-3 w-3 text-indigo-400" aria-hidden="true" />
                      Personalized
                    </span>
                  )}
                  {isItemPersonalized && product.personalizedScore !== undefined && product.personalizedScore > 0 && (
                    <span 
                      title={product.personalizationAdjustment ? `Personalized Match Score: ${Math.round(product.personalizedScore)}/100 (Adjustment: +${product.personalizationAdjustment.toFixed(1)})` : `Match Score: ${Math.round(product.personalizedScore)}/100`}
                      className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md text-[10px] font-mono font-bold bg-[var(--surface-accent)] border border-[var(--border-subtle)] text-indigo-300"
                    >
                      Score: {Math.round(product.personalizedScore)}/100
                    </span>
                  )}
                  {badges.map((b, idx) => renderBadge(b, idx))}
                </div>

                {/* Brand & Category */}
                <div className="flex items-center gap-1.5">
                  <span className="text-[10px] font-mono font-bold tracking-widest uppercase text-cyan-400">
                    {product.brand}
                  </span>
                  <span className="h-1 w-1 rounded-full bg-[var(--border-subtle)]" aria-hidden="true" />
                  <span className="text-[10px] font-medium text-[var(--color-muted-foreground)]">
                    {product.category}
                  </span>
                </div>
                
                {/* Title */}
                <h2 className="font-bold text-[var(--color-foreground)] text-base leading-snug mt-1.5 mb-2 line-clamp-2 group-hover:text-cyan-300 transition-colors">
                  {product.name}
                </h2>

                {/* Personalized Evidence (Preference Alignment) */}
                {isItemPersonalized && product.personalizedEvidence && product.personalizedEvidence.reasons && product.personalizedEvidence.reasons.length > 0 ? (
                  <div className="mb-3 px-3 py-2 rounded-xl bg-indigo-500/10 border border-indigo-500/20 flex items-start gap-1.5">
                    <Sparkles className="h-3 w-3 text-indigo-400 mt-0.5 flex-shrink-0" aria-hidden="true" />
                    <p className="text-[11px] text-indigo-300 line-clamp-1 font-medium">
                      {product.personalizedEvidence.reasons[0].reason || product.personalizedEvidence.summary}
                    </p>
                  </div>
                ) : isItemPersonalized && product.personalizedEvidence?.summary ? (
                  <div className="mb-3 px-3 py-2 rounded-xl bg-indigo-500/10 border border-indigo-500/20 flex items-start gap-1.5">
                    <Sparkles className="h-3 w-3 text-indigo-400 mt-0.5 flex-shrink-0" aria-hidden="true" />
                    <p className="text-[11px] text-indigo-300 line-clamp-1 font-medium">
                      {product.personalizedEvidence.summary}
                    </p>
                  </div>
                ) : reasons.length > 0 ? (
                  /* Standard Discovery Reason (Factual Explainability) */
                  <div className="mb-3 px-3 py-2 rounded-xl bg-[var(--surface-accent)]/60 border border-[var(--border-subtle)] flex items-start gap-1.5">
                    <HelpCircle className="h-3 w-3 text-cyan-400 mt-0.5 flex-shrink-0" aria-hidden="true" />
                    <p className="text-[11px] text-[var(--color-muted-foreground)] line-clamp-1">
                      {reasons[0]}
                    </p>
                  </div>
                ) : null}

                <p className="text-xs text-[var(--color-muted-foreground)] line-clamp-2 mb-4 leading-relaxed">
                  {product.description}
                </p>
              </div>

              {/* Pricing & Call to Action */}
              <div className="border-t border-[var(--border-subtle)] pt-4 flex items-center justify-between">
                <div className="flex flex-col">
                  {lowest !== undefined && lowest > 0 ? (
                    <>
                      <span className="text-[9px] text-[var(--color-muted-foreground)] uppercase font-bold tracking-wider">Prices From</span>
                      <span className="text-xl font-extrabold text-[var(--color-foreground)] font-mono">
                        {formatPrice(getDisplayPrice(lowest, currency), currency)}
                      </span>
                    </>
                  ) : (
                    <>
                      <span className="text-[9px] text-[var(--color-muted-foreground)] uppercase font-bold tracking-wider">Status</span>
                      <span className="text-xs font-semibold text-[var(--color-muted-foreground)]">
                        No prices listed
                      </span>
                    </>
                  )}
                </div>

                <div className="flex items-center gap-2">
                  <span className="text-xs font-semibold text-cyan-400 group-hover:text-cyan-300 transition-colors flex items-center gap-1.5">
                    Compare <ArrowRight className="h-3.5 w-3.5 group-hover:translate-x-1 transition-transform" aria-hidden="true" />
                  </span>
                </div>
              </div>
            </motion.article>
          );
        })}
      </motion.div>

      {/* Pagination Controls */}
      {totalPages > 1 && (
        <nav 
          aria-label="Search results pagination"
          className="flex items-center justify-between border-t border-[var(--border-subtle)] pt-6 mt-2"
        >
          <div className="text-xs text-[var(--color-muted-foreground)]">
            Showing Page <span className="font-semibold text-[var(--color-foreground)]">{page + 1}</span> of <span className="font-semibold text-[var(--color-foreground)]">{totalPages}</span> ({totalElements} total products)
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={page === 0}
              onClick={() => onPageChange(page - 1)}
              aria-label="Go to previous page"
              className="px-3.5 py-2 rounded-xl border border-[var(--glass-border)] bg-[var(--glass-bg)] text-xs font-semibold text-[var(--color-foreground)] hover:border-cyan-400/40 hover:text-cyan-300 disabled:opacity-30 disabled:cursor-not-allowed transition-all flex items-center gap-1.5 shadow-glass backdrop-blur-md cursor-pointer"
            >
              <ChevronLeft className="h-3.5 w-3.5" aria-hidden="true" /> Prev
            </button>

            <button
              type="button"
              disabled={page >= totalPages - 1}
              onClick={() => onPageChange(page + 1)}
              aria-label="Go to next page"
              className="px-3.5 py-2 rounded-xl border border-[var(--glass-border)] bg-[var(--glass-bg)] text-xs font-semibold text-[var(--color-foreground)] hover:border-cyan-400/40 hover:text-cyan-300 disabled:opacity-30 disabled:cursor-not-allowed transition-all flex items-center gap-1.5 shadow-glass backdrop-blur-md cursor-pointer"
            >
              Next <ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          </div>
        </nav>
      )}
    </div>
  );
});
