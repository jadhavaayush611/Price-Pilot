export interface CenterpieceObserverOptions {
  rootMargin?: string;
  reducedMotion?: boolean;
  meaningfulScrollPx?: number;
}

const DEFAULT_MEANINGFUL_SCROLL_PX = 80;

/**
 * Observes when the centerpiece container should load the 3D bundle and invokes {@code onEnter}
 * at most once, immediately cleaning up listeners.
 *
 * Approach rules:
 * - Initial partial visibility on desktop (e.g., 1440x900 at scrollY=0, ratio ~0.34) remains deferred.
 * - A 1px scroll or upward scroll does not trigger loading.
 * - Meaningful downward scroll (>= 80px) toward an initially-intersecting centerpiece triggers loading.
 * - Below-viewport centerpieces trigger upon entering the configured rootMargin while scrolling down.
 * - Centerpieces with >= 75% viewport intersection trigger immediately.
 */
export function observeCenterpieceEntry(
  element: Element | null,
  onEnter: () => void,
  options: CenterpieceObserverOptions = {}
): () => void {
  const {
    rootMargin = '100px 0px',
    reducedMotion = false,
    meaningfulScrollPx = DEFAULT_MEANINGFUL_SCROLL_PX,
  } = options;

  if (reducedMotion || !element || typeof IntersectionObserver === 'undefined') {
    return () => {};
  }

  const getScrollY = (): number =>
    typeof window !== 'undefined' && typeof window.scrollY === 'number' ? window.scrollY : 0;

  let triggered = false;
  let currentlyIntersecting = false;
  let seenInitialObservation = false;
  let wasInitiallyIntersecting = false;
  let lastRatio = 0;
  const initialScrollY = getScrollY();
  let lastScrollY = initialScrollY;
  let isScrollingDown = false;
  let hasScrolled = false;

  const cleanupListeners = () => {
    observer.disconnect();
    if (typeof window !== 'undefined' && typeof window.removeEventListener === 'function') {
      window.removeEventListener('scroll', handleScroll);
    }
  };

  const maybeTrigger = () => {
    if (triggered) {
      return;
    }

    const currentScrollY = getScrollY();
    const delta = currentScrollY - lastScrollY;
    if (delta !== 0) {
      hasScrolled = true;
      isScrollingDown = delta > 0;
      lastScrollY = currentScrollY;
    }

    if (!currentlyIntersecting) {
      return;
    }

    // Never trigger while actively scrolling upward
    if (hasScrolled && !isScrollingDown) {
      return;
    }

    // Threshold 1: Sufficiently visible in viewport (>= 75%) without upward scrolling
    if (lastRatio >= 0.75) {
      triggered = true;
      onEnter();
      cleanupListeners();
      return;
    }

    // Require downward scroll for remaining thresholds
    if (!isScrollingDown) {
      return;
    }

    // Threshold 2: Below-viewport centerpiece entered rootMargin while scrolling down
    if (!wasInitiallyIntersecting) {
      triggered = true;
      onEnter();
      cleanupListeners();
      return;
    }

    // Threshold 3: Initially partially visible centerpiece (e.g. 1440x900) approached via meaningful downward scroll
    if (currentScrollY - initialScrollY >= meaningfulScrollPx) {
      triggered = true;
      onEnter();
      cleanupListeners();
    }
  };

  const handleScroll = () => {
    maybeTrigger();
  };

  const observer = new IntersectionObserver(
    (entries) => {
      const intersectingEntries = entries.filter((entry) => entry.isIntersecting);
      const isNowIntersecting = intersectingEntries.length > 0;

      if (!seenInitialObservation) {
        seenInitialObservation = true;
        wasInitiallyIntersecting = isNowIntersecting;
      }

      if (isNowIntersecting) {
        currentlyIntersecting = true;
        lastRatio = Math.max(...intersectingEntries.map((entry) => entry.intersectionRatio ?? 0));
        maybeTrigger();
      } else {
        currentlyIntersecting = false;
        lastRatio = 0;
      }
    },
    { rootMargin, threshold: [0.05, 0.75] }
  );

  observer.observe(element);
  if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
    window.addEventListener('scroll', handleScroll, { passive: true });
  }

  return cleanupListeners;
}
