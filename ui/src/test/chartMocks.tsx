import { cloneElement, isValidElement, type ReactNode } from 'react';
import { vi } from 'vitest';

/**
 * Mocks for the charts and maps of the replay Analysis in jsdom, which lays nothing out:
 * recharts gets a fixed size, so its charts draw, and react-leaflet becomes plain elements.
 *
 * Use them from a hoisted mock:
 * `vi.mock('recharts', async (original) => (await import('<path>/test/chartMocks')).sizedRecharts(original))`.
 */
export async function sizedRecharts(original: () => Promise<unknown>) {
  const actual = (await original()) as Record<string, unknown>;
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: ReactNode }) => (
      <div style={{ width: 600, height: 200 }}>
        {isValidElement<{ width?: number; height?: number }>(children) ? cloneElement(children, { width: 600, height: 200 }) : children}
      </div>
    ),
  };
}

/** react-leaflet as plain elements: the map, each line (with its points) and each marker. */
export function plainLeaflet() {
  return {
    MapContainer: ({ children }: { children: ReactNode }) => <div data-testid="map">{children}</div>,
    TileLayer: () => <div data-testid="tiles" />,
    Polyline: ({ positions, pathOptions }: { positions: [number, number][]; pathOptions: { color?: string } }) => (
      <div data-testid="route" data-points={positions.length} data-color={pathOptions.color} />
    ),
    CircleMarker: ({ children }: { children?: ReactNode }) => <div data-testid="dot">{children}</div>,
    Tooltip: ({ children }: { children: ReactNode }) => <span>{children}</span>,
    Polygon: () => null,
    useMap: () => ({ fitBounds: vi.fn(), getBounds: vi.fn(), getZoom: () => 10, on: vi.fn(), off: vi.fn() }),
  };
}

/** The slider of the routes measures its thumb; jsdom has no ResizeObserver. Call it in beforeAll. */
export function stubResizeObserver() {
  globalThis.ResizeObserver ??= class {
    observe() {}
    unobserve() {}
    disconnect() {}
  };
}
