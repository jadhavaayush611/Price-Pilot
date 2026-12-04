import React, { useState, useEffect } from 'react';
import { apiService } from '../services/api';
import type { PriceHistory } from '../types';
import { formatPrice, getDisplayPrice, type CurrencyCode } from '../currency';
import { 
  History, 
  TrendingDown, 
  TrendingUp, 
  ChevronLeft, 
  ChevronRight, 
  Calendar, 
  ShoppingBag, 
  ArrowRight,
  Loader2
} from 'lucide-react';
import { motion } from 'framer-motion';
import { GlassPanel } from './common/GlassPanel';

interface PriceHistorySectionProps {
  productId: string;
  currency: CurrencyCode;
}

export const PriceHistorySection: React.FC<PriceHistorySectionProps> = ({ productId, currency }) => {
  const [history, setHistory] = useState<PriceHistory[]>([]);
  const [loading, setLoading] = useState(true);
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const pageSize = 5;

  useEffect(() => {
    const fetchHistory = async () => {
      setLoading(true);
      try {
        const response = await apiService.getProductPriceHistory(productId, currentPage, pageSize);
        setHistory(response.content);
        setTotalPages(response.totalPages);
        setTotalElements(response.totalElements);
      } catch (err) {
        console.error("Failed to load price history", err);
      } finally {
        setLoading(false);
      }
    };

    fetchHistory();
  }, [productId, currentPage]);

  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('en-IN', {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
    });
  };

  return (
    <motion.div 
      initial={{ opacity: 0, y: 20 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.4 }}
      className="w-full mt-8"
    >
      <GlassPanel variant="default" className="p-6">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 mb-6 pb-5 border-b border-[var(--glass-border)]">
          <div className="flex items-center gap-3">
            <div className="h-10 w-10 rounded-2xl bg-cyan-500/10 border border-cyan-500/25 flex items-center justify-center text-cyan-400 shadow-[0_0_12px_rgba(6,182,212,0.2)]">
              <History className="h-5 w-5" />
            </div>
            <div>
              <h3 className="text-lg font-bold text-[var(--color-foreground)] tracking-tight">Price History</h3>
              <p className="text-xs text-[var(--color-muted-foreground)] mt-0.5">Historical tracking of price changes over time</p>
            </div>
          </div>

          {!loading && totalElements > 0 && (
            <span className="self-start sm:self-auto px-3 py-1 rounded-full bg-[var(--glass-surface-accent)] border border-[var(--glass-border)] text-[10px] font-mono font-bold text-cyan-400 uppercase tracking-wider">
              {totalElements} {totalElements === 1 ? 'record' : 'records'} found
            </span>
          )}
        </div>

        {loading ? (
          <div className="flex flex-col items-center justify-center py-16 text-[var(--color-muted-foreground)]">
            <Loader2 className="h-8 w-8 animate-spin text-cyan-400 mb-2" />
            <span className="text-xs font-mono font-semibold text-[var(--color-muted-foreground)]">Analyzing price trends...</span>
          </div>
        ) : history.length === 0 ? (
          <div className="flex flex-col items-center justify-center py-12 px-6 border border-[var(--glass-border)] border-dashed rounded-2xl bg-[var(--glass-surface-accent)]/30 text-center">
            <div className="h-12 w-12 rounded-full bg-[var(--glass-surface-accent)] border border-[var(--glass-border)] flex items-center justify-center text-[var(--color-muted-foreground)] mb-3.5">
              <History className="h-6 w-6" />
            </div>
            <h4 className="text-sm font-semibold text-[var(--color-foreground)] mb-1">No Price History Yet</h4>
            <p className="text-xs text-[var(--color-muted-foreground)] max-w-xs leading-relaxed">
              We are actively monitoring this product's price. When a price change is detected from any seller, the history will populate here.
            </p>
          </div>
        ) : (
          <div className="flex flex-col">
            <div className="overflow-hidden rounded-2xl border border-[var(--glass-border)] bg-[var(--glass-bg)]">
              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse">
                  <thead>
                    <tr className="border-b border-[var(--glass-border)] bg-[var(--glass-surface-accent)]/80 text-[10px] font-mono font-bold uppercase tracking-widest text-[var(--color-muted-foreground)]">
                      <th className="px-5 py-4">Date</th>
                      <th className="px-5 py-4">Seller</th>
                      <th className="px-5 py-4">Price Change</th>
                      <th className="px-5 py-4">Difference</th>
                      <th className="px-5 py-4 text-right">Trend</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--glass-border)]/60 text-sm">
                    {history.map((record) => {
                      const oldPriceLocal = getDisplayPrice(record.oldPrice, currency);
                      const newPriceLocal = getDisplayPrice(record.newPrice, currency);
                      const diffLocal = Math.abs(newPriceLocal - oldPriceLocal);
                      const isDrop = record.priceDifference < 0;
                      return (
                        <tr
                          key={record.id}
                          className="transition-all hover:bg-[var(--glass-border)]/20"
                        >
                          {/* Date */}
                          <td className="px-5 py-4 font-mono font-medium text-[var(--color-foreground)]">
                            <div className="flex items-center gap-2">
                              <Calendar className="h-3.5 w-3.5 text-[var(--color-muted-foreground)]" />
                              <span>{formatDate(record.changedAt)}</span>
                            </div>
                          </td>

                          {/* Seller */}
                          <td className="px-5 py-4">
                            <div className="flex items-center gap-2.5">
                              <div className="h-6 px-2.5 rounded-lg bg-[var(--glass-surface-accent)] border border-[var(--glass-border)] flex items-center justify-center text-[9px] font-mono font-extrabold text-[var(--color-foreground)] uppercase tracking-wider">
                                <ShoppingBag className="h-3 w-3 mr-1 text-cyan-400" />
                                {record.sellerName}
                              </div>
                            </div>
                          </td>

                          {/* Price Change */}
                          <td className="px-5 py-4">
                            <div className="flex items-center gap-2 font-mono font-semibold">
                              <span className="text-[var(--color-muted-foreground)] line-through text-xs">
                                {formatPrice(oldPriceLocal, currency)}
                              </span>
                              <ArrowRight className="h-3 w-3 text-[var(--color-muted-foreground)]" />
                              <span className="text-[var(--color-foreground)] font-bold">
                                {formatPrice(newPriceLocal, currency)}
                              </span>
                            </div>
                          </td>

                          {/* Difference */}
                          <td className="px-5 py-4 font-mono font-bold">
                            <span className={isDrop ? 'text-emerald-400' : 'text-rose-400'}>
                              {isDrop ? '-' : '+'}{formatPrice(diffLocal, currency)}
                            </span>
                          </td>

                          {/* Trend Indicator */}
                          <td className="px-5 py-4 text-right">
                            <span className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-mono font-bold ${
                              isDrop
                                ? 'text-emerald-400 bg-emerald-500/15 border border-emerald-500/30'
                                : 'text-rose-400 bg-rose-500/15 border border-rose-500/30'
                            }`}>
                              {isDrop ? (
                                <>
                                  <TrendingDown className="h-3 w-3" />
                                  <span>{Math.abs(record.changePercentage).toFixed(2)}% drop</span>
                                </>
                              ) : (
                                <>
                                  <TrendingUp className="h-3 w-3" />
                                  <span>{record.changePercentage.toFixed(2)}% rise</span>
                                </>
                              )}
                            </span>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </div>

            {/* Pagination Controls */}
            {totalPages > 1 && (
              <div className="flex items-center justify-between gap-4 mt-5 pt-3">
                <span className="text-[11px] font-mono text-[var(--color-muted-foreground)] font-medium">
                  Page {currentPage + 1} of {totalPages}
                </span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setCurrentPage(prev => Math.max(0, prev - 1))}
                    disabled={currentPage === 0}
                    aria-label="Previous price history page"
                    className="p-2 rounded-xl border border-[var(--glass-border)] bg-[var(--glass-surface-accent)] hover:bg-[var(--glass-border)]/40 disabled:opacity-30 text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)] transition-all cursor-pointer shadow-xs"
                  >
                    <ChevronLeft className="h-4 w-4" aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={() => setCurrentPage(prev => Math.min(totalPages - 1, prev + 1))}
                    disabled={currentPage === totalPages - 1}
                    aria-label="Next price history page"
                    className="p-2 rounded-xl border border-[var(--glass-border)] bg-[var(--glass-surface-accent)] hover:bg-[var(--glass-border)]/40 disabled:opacity-30 text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)] transition-all cursor-pointer shadow-xs"
                  >
                    <ChevronRight className="h-4 w-4" aria-hidden="true" />
                  </button>
                </div>
              </div>
            )}
          </div>
        )}
      </GlassPanel>
    </motion.div>
  );
};
