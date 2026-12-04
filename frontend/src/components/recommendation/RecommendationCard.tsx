import React from 'react';
import { Link } from 'react-router-dom';
import type { ProductWithPrices, ProductScore, EvidenceItem } from '../../types';
import { Award, CheckCircle2, AlertTriangle, ShieldCheck, Tag, Sparkles, UserCheck } from 'lucide-react';
import { formatPrice, getSavedCurrency, getDisplayPrice } from '../../currency';
import { ProductImage } from '../common/ProductImage';
import { GlassPanel } from '../common/GlassPanel';
import { ConfidenceRing } from '../common/ConfidenceRing';

export interface RecommendationCardProps {
  product: ProductWithPrices;
  score?: ProductScore;
  isRecommended?: boolean;
  recommendationType?: string;
  confidence?: number;
  explanation?: string;
  supportingFactors?: string[];
  tradeOffs?: string[];
  evidence?: EvidenceItem[];
  personalizationEvidence?: EvidenceItem[];
  isPersonalized?: boolean;
}

export const RecommendationCard: React.FC<RecommendationCardProps> = ({
  product,
  score,
  isRecommended = false,
  recommendationType = 'BEST OVERALL',
  confidence,
  explanation,
  supportingFactors,
  tradeOffs,
  evidence,
  personalizationEvidence,
  isPersonalized = false,
}) => {
  const currency = getSavedCurrency();
  const badgeText = isRecommended
    ? (recommendationType || 'BEST OVERALL').toUpperCase()
    : score?.recommendationBadge || 'ALTERNATIVE';

  const rawScore = typeof score?.overallScore === 'number' && Number.isFinite(score.overallScore)
    ? Math.round(score.overallScore) 
    : null;
  const isScorePresent = rawScore !== null;

  const rawConfidence = typeof confidence === 'number' && Number.isFinite(confidence) ? confidence : null;
  const confidencePercent: number | null = rawConfidence !== null
    ? Math.round(rawConfidence <= 1 && rawConfidence >= 0 ? rawConfidence * 100 : rawConfidence)
    : null;
  const isConfidencePresent = typeof confidencePercent === 'number' && Number.isFinite(confidencePercent);

  // Determine display price
  const rawPrice = product.lowestPrice ?? (product.prices && product.prices.length > 0 ? product.prices[0].currentPrice : undefined);
  const displayPrice = rawPrice !== undefined ? getDisplayPrice(rawPrice, currency) : undefined;

  const hasPersonalization = isPersonalized || (personalizationEvidence && personalizationEvidence.length > 0) || (score?.personalizationContribution && score.personalizationContribution !== 0);

  return (
    <GlassPanel
      as="article"
      variant={isRecommended ? 'glow-cyan' : hasPersonalization ? 'glow-indigo' : 'default'}
      className={`group p-5 transition-all duration-300 flex flex-col justify-between hover:scale-[1.01] ${
        isRecommended
          ? 'border-cyan-500/40 shadow-glow-cyan/20 ring-1 ring-cyan-500/20'
          : hasPersonalization
          ? 'border-indigo-500/40 shadow-glow-indigo/20'
          : 'border-[var(--glass-border)] hover:border-cyan-500/30'
      }`}
      aria-label={`Recommendation for ${product.name}`}
    >
      <div className="space-y-4">
        {/* Top Header & Badges */}
        <div className="flex items-center justify-between gap-3 flex-wrap">
          <div className="flex items-center gap-2 flex-wrap">
            <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-muted-foreground)] bg-[var(--glass-surface-accent)] border border-[var(--glass-border)] px-2.5 py-0.5 rounded-full">
              {product.brand}
            </span>
            {product.category && (
              <span className="text-[10px] font-mono font-medium text-[var(--color-muted-foreground)] bg-[var(--glass-surface-accent)]/60 border border-[var(--glass-border)] px-2 py-0.5 rounded-full">
                {product.category}
              </span>
            )}
            {isRecommended && (
              <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-cyan-300 bg-cyan-500/15 border border-cyan-500/30 px-2.5 py-0.5 rounded-full flex items-center gap-1 shadow-sm">
                <Award className="w-3 h-3 text-cyan-400" />
                <span>{badgeText}</span>
              </span>
            )}
            {hasPersonalization && !isRecommended && (
              <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-indigo-300 bg-indigo-500/15 border border-indigo-500/30 px-2.5 py-0.5 rounded-full flex items-center gap-1">
                <Sparkles className="w-2.5 h-2.5 text-indigo-400" />
                <span>Personalized</span>
              </span>
            )}
          </div>

          <div className="flex items-center gap-2.5">
            {isConfidencePresent ? (
              <>
                <ConfidenceRing
                  value={confidencePercent!}
                  valueScale="percentage"
                  showPercentage={true}
                  size={34}
                  strokeWidth={3}
                  glow={hasPersonalization ? 'indigo' : isRecommended ? 'cyan' : 'emerald'}
                  label="Confidence"
                />
                <div className="flex flex-col font-mono text-xs">
                  <span
                    title="Confidence calculated from score separation, data completeness, and evidence volume"
                    className="text-[var(--color-foreground)] font-semibold flex items-center gap-1"
                  >
                    <ShieldCheck className="w-2.5 h-2.5 text-cyan-400" />
                    <span className="text-[10px] text-[var(--color-muted-foreground)]">Confidence:</span>
                    <strong className="text-cyan-400">{confidencePercent}%</strong>
                  </span>
                  {isScorePresent ? (
                    <span
                      title={score?.baseScore !== undefined && score?.personalizationContribution !== undefined
                        ? `Base Score: ${Math.round(score.baseScore)} | Preference Match: ${score.personalizationContribution >= 0 ? '+' : ''}${score.personalizationContribution.toFixed(1)}`
                        : 'Deterministic Recommendation Score'}
                      className="text-[10px] text-[var(--color-muted-foreground)] flex items-center gap-1"
                    >
                      <span>Score:</span>
                      <strong className={hasPersonalization ? "text-indigo-400" : isRecommended ? "text-cyan-400" : "text-emerald-400"}>
                        {rawScore}
                      </strong>
                      <span>/100</span>
                    </span>
                  ) : (
                    <span className="text-[10px] text-[var(--color-muted-foreground)] italic">
                      Score unavailable
                    </span>
                  )}
                </div>
              </>
            ) : isScorePresent ? (
              <>
                <ConfidenceRing
                  value={rawScore!}
                  valueScale="percentage"
                  showPercentage={false}
                  size={34}
                  strokeWidth={3}
                  glow={hasPersonalization ? 'indigo' : isRecommended ? 'cyan' : 'emerald'}
                  label="Score"
                />
                <div className="flex flex-col font-mono text-xs">
                  <span className="sr-only">Confidence unavailable</span>
                  <span
                    title={score?.baseScore !== undefined && score?.personalizationContribution !== undefined
                      ? `Base Score: ${Math.round(score.baseScore)} | Preference Match: ${score.personalizationContribution >= 0 ? '+' : ''}${score.personalizationContribution.toFixed(1)}`
                      : 'Deterministic Recommendation Score'}
                    className="text-[var(--color-foreground)] font-semibold flex items-center gap-1"
                  >
                    <span className="text-[10px] text-[var(--color-muted-foreground)]">Score:</span>
                    <strong className={hasPersonalization ? "text-indigo-400" : isRecommended ? "text-cyan-400" : "text-emerald-400"}>
                      {rawScore}
                    </strong>
                    <span className="text-[10px] text-[var(--color-muted-foreground)]">/100</span>
                  </span>
                </div>
              </>
            ) : (
              <div className="flex flex-col font-mono text-xs">
                <span className="sr-only">Confidence unavailable</span>
                <span className="text-[11px] text-[var(--color-muted-foreground)] italic font-medium px-2 py-1 rounded-lg bg-[var(--glass-surface-accent)]/50 border border-[var(--glass-border)]">
                  Score unavailable
                </span>
              </div>
            )}
          </div>
        </div>

        {/* Product Image */}
        <div className="h-44 w-full bg-[var(--glass-surface-accent)]/50 rounded-2xl p-3 flex items-center justify-center group-hover:scale-[1.02] transition-transform overflow-hidden border border-[var(--glass-border)] shadow-inner">
          <ProductImage
            src={product.imageUrl}
            alt={product.name}
            category={product.category}
            className="h-full w-full object-contain filter drop-shadow-md"
            showFallbackText
            fallbackText={product.brand}
          />
        </div>

        {/* Product Identity & Objective Facts */}
        <div className="space-y-1">
          <h2 className="text-sm font-semibold text-[var(--color-foreground)] line-clamp-2 transition-colors">
            {product.name}
          </h2>
          <p className="text-xs text-[var(--color-muted-foreground)] line-clamp-2">{product.description}</p>
        </div>

        {/* AI/Deterministic Explanation Callout */}
        {explanation && (
          <p className="text-xs text-[var(--color-muted-foreground)] italic bg-[var(--glass-bg)] p-3 rounded-xl border border-[var(--glass-border)] leading-relaxed">
            "{explanation}"
          </p>
        )}

        {/* Personalized Evidence Section ("Why this matches you") */}
        {personalizationEvidence && personalizationEvidence.length > 0 && (
          <section aria-label="Why this matches your preferences" className="bg-indigo-500/10 border border-indigo-500/25 rounded-xl p-3 space-y-2">
            <h3 className="text-xs font-mono font-bold text-indigo-300 flex items-center gap-1.5 uppercase tracking-wide">
              <UserCheck className="w-3.5 h-3.5 text-indigo-400 shrink-0" />
              Matches Your Preferences
            </h3>
            <ul className="space-y-1.5 text-xs text-[var(--color-foreground)]">
              {personalizationEvidence.map((ev, idx) => (
                <li key={idx} className="flex items-start gap-1.5">
                  <span className={ev.positive ? "text-indigo-400 font-bold shrink-0" : "text-amber-400 font-bold shrink-0"}>
                    {ev.positive ? "★" : "•"}
                  </span>
                  <span>{ev.description}</span>
                </li>
              ))}
            </ul>
          </section>
        )}

        {/* Supporting Factors ("Objective Product Strengths") */}
        {isRecommended && supportingFactors && supportingFactors.length > 0 && (
          <section aria-label="Why this product" className="bg-emerald-500/10 border border-emerald-500/25 rounded-xl p-3 space-y-2">
            <h3 className="text-xs font-mono font-bold text-emerald-400 flex items-center gap-1.5 uppercase tracking-wide">
              <CheckCircle2 className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
              Product Intelligence Facts
            </h3>
            <ul className="space-y-1 text-xs text-[var(--color-muted-foreground)]">
              {supportingFactors.map((factor, idx) => (
                <li key={idx} className="flex items-start gap-1.5">
                  <span className="text-emerald-400 font-bold shrink-0">✓</span>
                  <span>{factor}</span>
                </li>
              ))}
            </ul>
          </section>
        )}

        {/* Trade-offs Section */}
        {isRecommended && tradeOffs && tradeOffs.length > 0 && (
          <section aria-label="Trade-offs" className="bg-amber-500/10 border border-amber-500/25 rounded-xl p-3 space-y-2">
            <h4 className="text-xs font-mono font-bold text-amber-300 flex items-center gap-1.5 uppercase tracking-wide">
              <AlertTriangle className="w-3.5 h-3.5 text-amber-400 shrink-0" />
              Trade-offs to Consider:
            </h4>
            <ul className="space-y-1 text-xs text-[var(--color-muted-foreground)]">
              {tradeOffs.map((tradeOff, idx) => (
                <li key={idx} className="flex items-start gap-1.5">
                  <span className="text-amber-400 shrink-0">•</span>
                  <span>{tradeOff}</span>
                </li>
              ))}
            </ul>
          </section>
        )}

        {/* Objective Evidence Badges */}
        {evidence && evidence.length > 0 && (
          <div className="flex flex-wrap gap-1.5 pt-1">
            {evidence.map((ev, idx) => (
              <span
                key={idx}
                className={`text-[10px] font-mono px-2.5 py-0.5 rounded-full border flex items-center gap-1 ${
                  ev.positive
                    ? 'text-emerald-300 bg-emerald-500/15 border-emerald-500/30'
                    : 'text-[var(--color-muted-foreground)] bg-[var(--glass-surface-accent)] border border-[var(--glass-border)]'
                }`}
              >
                <Tag className="w-2.5 h-2.5" />
                <span>{ev.description || ev.type.replace(/_/g, ' ')}</span>
              </span>
            ))}
          </div>
        )}
      </div>

      {/* Footer / Factual Price & CTA */}
      <div className="pt-4 mt-4 border-t border-[var(--glass-border)] flex items-center justify-between">
        <div>
          <span className="text-[10px] text-[var(--color-muted-foreground)] font-mono block uppercase font-medium">Best Market Price</span>
          <span className="text-sm font-black font-mono text-[var(--color-foreground)]">
            {displayPrice !== undefined ? formatPrice(displayPrice, currency) : 'Check sellers'}
          </span>
        </div>

        <Link
          to={`/product/${product.id}`}
          className="px-4 py-2 text-xs font-bold text-cyan-400 bg-cyan-500/10 border border-cyan-500/30 rounded-xl hover:bg-cyan-500/20 active:scale-[0.98] transition-all shadow-xs"
        >
          View Details
        </Link>
      </div>
    </GlassPanel>
  );
};

