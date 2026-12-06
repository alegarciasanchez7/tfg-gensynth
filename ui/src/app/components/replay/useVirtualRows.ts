import { useCallback, useEffect, useState, type RefObject, type UIEvent } from 'react';

/** Height of the viewport when the browser reports none (hidden, or tests without layout). */
const FALLBACK_VIEWPORT_PX = 600;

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

  const first = Math.floor(scrollTop / rowHeight);
  const visible = Math.ceil(viewportHeight / rowHeight);
  const start = Math.max(0, Math.min(rowCount, first - overscan));
  const end = Math.max(start, Math.min(rowCount, first + visible + overscan));
  return { start, end, totalHeight: rowCount * rowHeight, offsetTop: start * rowHeight, onScroll };
}
