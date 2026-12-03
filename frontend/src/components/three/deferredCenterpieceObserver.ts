export interface CenterpieceObserverOptions {
  rootMargin?: string;
  reducedMotion?: boolean;
}

/**
 * Observes when the centerpiece container approaches the viewport and invokes {@code onEnter}
 * at most once, immediately disconnecting the observer. Skips observation when reduced motion
 * is enabled or {@code IntersectionObserver} is unavailable.
 */
export function observeCenterpieceEntry(
  element: Element | null,
  onEnter: () => void,
  options: CenterpieceObserverOptions = {}
): () => void {
  const { rootMargin = '200px 0px', reducedMotion = false } = options;
  if (reducedMotion || !element || typeof IntersectionObserver === 'undefined') {
    return () => {};
  }

  const observer = new IntersectionObserver(
    (entries) => {
      if (entries.some((entry) => entry.isIntersecting)) {
        onEnter();
        observer.disconnect();
      }
    },
    { rootMargin, threshold: 0.01 }
  );
  observer.observe(element);
  return () => observer.disconnect();
}
