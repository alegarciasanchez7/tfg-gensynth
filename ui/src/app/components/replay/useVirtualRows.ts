import { useCallback, useEffect, useState, type RefObject, type UIEvent } from 'react';

/** Height of the viewport when the browser reports none (hidden, or tests without layout). */
const FALLBACK_VIEWPORT_PX = 600;

/**
 * Tallest list the scroll bar spans. Browsers cap an element's height (about 33.5 million pixels
 * in Chromium, less in others), so a longer list scrolls in proportion: the scroll bar spans this
 * height and its position picks the same share of the rows.
 */
export const MAX_SCROLL_HEIGHT_PX = 10_000_000;

export interface VirtualRows {
  /** First row to render. */
  start: number;
  /** Row after the last one to render. */
  end: number;
  /** Height of all the rows, so the scroll bar matches the whole list. */
  totalHeight: number;
  /** Space above the first rendered row. */
  offsetTop: number;
  /** Pass to the onScroll of the scrolling element. */
  onScroll: (event: UIEvent<HTMLElement>) => void;
}

/**
 * Renders only the rows of a long list that are in view (plus a few around them). Every row has
 * the same height, so the visible rows follow from the scroll position alone.
 *
 * @param viewportRef the scrolling element
 * @param rowCount    rows of the whole list
 * @param rowHeight   height of one row, in pixels
 * @param overscan    rows rendered above and below the visible ones
 */
export function useVirtualRows(
  viewportRef: RefObject<HTMLElement | null>,
  rowCount: number,
  rowHeight: number,
  overscan = 10,
): VirtualRows {
  const [scrollTop, setScrollTop] = useState(0);
  const [viewportHeight, setViewportHeight] = useState(FALLBACK_VIEWPORT_PX);

  useEffect(() => {
    const element = viewportRef.current;
    if (!element) return undefined;
    const measure = () => setViewportHeight(element.clientHeight || FALLBACK_VIEWPORT_PX);
    measure();
    if (typeof ResizeObserver === 'undefined') return undefined;
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [viewportRef]);

  const onScroll = useCallback((event: UIEvent<HTMLElement>) => {
    setScrollTop(event.currentTarget.scrollTop);
  }, []);

  const realHeight = rowCount * rowHeight;
  const totalHeight = Math.min(realHeight, MAX_SCROLL_HEIGHT_PX);
  // Where the view is in the whole list: the scroll position itself, or its share when scaled
  const scrollRange = totalHeight - viewportHeight;
  const realTop = realHeight === totalHeight || scrollRange <= 0
    ? scrollTop
    : Math.min(scrollTop, scrollRange) * ((realHeight - viewportHeight) / scrollRange);

  const first = Math.floor(realTop / rowHeight);
  const visible = Math.ceil(viewportHeight / rowHeight);
  const start = Math.max(0, Math.min(rowCount, first - overscan));
  const end = Math.max(start, Math.min(rowCount, first + visible + overscan));
  // The rendered rows sit where the view is, so the row at realTop shows at the scroll position
  const offsetTop = Math.max(0, start * rowHeight - (realTop - scrollTop));
  return { start, end, totalHeight, offsetTop, onScroll };
}
