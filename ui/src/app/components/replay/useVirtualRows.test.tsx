import { describe, expect, it } from 'vitest';
import { act, renderHook } from '@testing-library/react';
import type { UIEvent } from 'react';
import { MAX_SCROLL_HEIGHT_PX, useVirtualRows } from './useVirtualRows';

function scrollEvent(scrollTop: number): UIEvent<HTMLElement> {
  return { currentTarget: { scrollTop } } as unknown as UIEvent<HTMLElement>;
}

describe('useVirtualRows', () => {
  it('renders the rows in view plus the overscan', () => {
    const ref = { current: null };
    const { result } = renderHook(() => useVirtualRows(ref, 10_000, 20, 5));

    // 600 px of viewport when the browser reports none: 30 rows, plus 5 below
    expect(result.current.start).toBe(0);
    expect(result.current.end).toBe(35);
    expect(result.current.totalHeight).toBe(200_000);
    expect(result.current.offsetTop).toBe(0);

    act(() => result.current.onScroll(scrollEvent(2_000)));
    expect(result.current.start).toBe(95);
    expect(result.current.end).toBe(135);
    expect(result.current.offsetTop).toBe(95 * 20);
  });

  it('never goes past the last row', () => {
    const ref = { current: null };
    const { result } = renderHook(() => useVirtualRows(ref, 12, 20, 5));
    expect(result.current.end).toBe(12);

    act(() => result.current.onScroll(scrollEvent(10_000)));
    expect(result.current.start).toBe(12);
    expect(result.current.end).toBe(12);

    const empty = renderHook(() => useVirtualRows(ref, 0, 20)).result.current;
    expect([empty.start, empty.end, empty.totalHeight]).toEqual([0, 0, 0]);
  });

  it('scrolls a list taller than the browser allows in proportion, reaching its last row', () => {
    const ref = { current: null };
    // 1.5 million rows of 24 px: 36 million pixels, over what browsers can scroll
    const { result } = renderHook(() => useVirtualRows(ref, 1_500_000, 24, 5));
    expect(result.current.totalHeight).toBe(MAX_SCROLL_HEIGHT_PX);

    const bottom = MAX_SCROLL_HEIGHT_PX - 600;
    act(() => result.current.onScroll(scrollEvent(bottom)));
    expect(result.current.end).toBe(1_500_000);
    // The last row ends at the bottom of the list
    expect(result.current.offsetTop + (result.current.end - result.current.start) * 24).toBe(MAX_SCROLL_HEIGHT_PX);

    act(() => result.current.onScroll(scrollEvent(bottom / 2)));
    const middle = result.current.start + 5 + 12;
    expect(Math.abs(middle - 750_000)).toBeLessThan(30);
  });
});
