import React, { lazy, Suspense, useEffect, useRef, useState } from 'react';
import { ErrorBoundary } from '../ErrorBoundary';
import { Intelligence2DFallbackCenterpiece } from './Intelligence2DFallbackCenterpiece';
import { observeCenterpieceEntry } from './deferredCenterpieceObserver';
import type { ProductWithPrices } from '../../types';

export interface DeferredIntelligenceCenterpieceProps {
  products?: ProductWithPrices[];
  onSelectProduct?: (productId: string) => void;
  rootMargin?: string;
  reducedMotion?: boolean;
  canvasLoader?: () => Promise<{ default: React.ComponentType<{ products?: ProductWithPrices[]; onSelectProduct?: (productId: string) => void }> }>;
}

const DefaultLazyIntelligenceCanvas = lazy(() => import('./IntelligenceCanvas'));

export const DeferredIntelligenceCenterpiece: React.FC<DeferredIntelligenceCenterpieceProps> = ({
  products = [],
  onSelectProduct,
  rootMargin = '100px 0px',
  reducedMotion,
  canvasLoader,
}) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const [shouldLoad3D, setShouldLoad3D] = useState(false);
  const [CustomCanvas, setCustomCanvas] = useState<React.ComponentType<{
    products?: ProductWithPrices[];
    onSelectProduct?: (productId: string) => void;
  }> | null>(null);
  const [systemReducedMotion, setSystemReducedMotion] = useState<boolean>(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return false;
    }
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  });

  const isReducedMotion = reducedMotion ?? systemReducedMotion;

  useEffect(() => {
    if (reducedMotion !== undefined || typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return;
    }
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = (event: MediaQueryListEvent) => setSystemReducedMotion(event.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, [reducedMotion]);

  useEffect(() => {
    if (shouldLoad3D || isReducedMotion) {
      return;
    }
    return observeCenterpieceEntry(
      containerRef.current,
      () => setShouldLoad3D(true),
      { rootMargin, reducedMotion: isReducedMotion }
    );
  }, [shouldLoad3D, isReducedMotion, rootMargin]);

  useEffect(() => {
    if (!shouldLoad3D || isReducedMotion || !canvasLoader) {
      return;
    }
    let active = true;
    canvasLoader().then((mod) => {
      if (active) {
        setCustomCanvas(() => mod.default);
      }
    });
    return () => {
      active = false;
    };
  }, [shouldLoad3D, isReducedMotion, canvasLoader]);

  const fallback2D = (
    <Intelligence2DFallbackCenterpiece
      products={products}
      onSelectProduct={onSelectProduct}
      reducedMotion={isReducedMotion}
      reason={isReducedMotion ? 'reduced-motion' : 'fallback'}
    />
  );

  const show3D = shouldLoad3D && !isReducedMotion;
  const CanvasToRender = canvasLoader ? CustomCanvas : DefaultLazyIntelligenceCanvas;

  return (
    <div ref={containerRef} data-testid="deferred-intelligence-centerpiece" data-3d-triggered={show3D ? 'true' : 'false'}>
      {show3D && CanvasToRender ? (
        <ErrorBoundary
          fallback={
            <Intelligence2DFallbackCenterpiece
              products={products}
              onSelectProduct={onSelectProduct}
              reducedMotion={isReducedMotion}
              reason="webgl-unavailable"
            />
          }
        >
          <Suspense fallback={fallback2D}>
            <CanvasToRender products={products} onSelectProduct={onSelectProduct} />
          </Suspense>
        </ErrorBoundary>
      ) : (
        fallback2D
      )}
    </div>
  );
};

export default DeferredIntelligenceCenterpiece;
