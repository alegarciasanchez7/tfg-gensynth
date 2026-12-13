import { formatClock } from '../../../core/replayFormat';

/** Look and helpers shared by the charts of the Analysis tab. */

/** Ticks of the chart axes: small secondary text. */
export const AXIS_TICK = { fontSize: 10, fill: 'var(--c-tx4)', fontFamily: 'JetBrains Mono, monospace' };
/** Gridlines and axes: hairlines that stay behind the data. */
export const GRID_STROKE = 'var(--c-br2)';
export const AXIS_STROKE = 'var(--c-br3)';

/** Time of day of a chart axis: `18:30:12`. */
export function axisClock(epochMs: number): string {
  return formatClock(epochMs).slice(0, 8);
}

/** What a tooltip of the charts receives: the row of the data under the pointer. */
export interface ChartTipProps<T> {
  active?: boolean;
  payload?: { payload?: T }[];
}

/** The row under the pointer, or null when the tooltip is hidden. */
export function tipRow<T>({ active, payload }: ChartTipProps<T>): T | null {
  return active ? payload?.[0]?.payload ?? null : null;
}
