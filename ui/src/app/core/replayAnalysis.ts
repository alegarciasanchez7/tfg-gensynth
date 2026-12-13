import type {
  RecordingFlowInfo, ReplayAnalysisRate, ReplayCategorySeries, ReplayNumberSeries, ReplayPointSeries,
} from '../types';

/**
 * What the Analysis tab of the replay mode draws, worked out from the analysis the Core sends:
 * colours of the flows, rows of the charts and number formats.
 */

/** Values of a number variable the Core keeps for its histogram (RecordingAnalyzer.SAMPLE_LIMIT). */
export const ANALYSIS_SAMPLE_LIMIT = 100_000;
/** Points the Core keeps of each point variable and flow (RecordingAnalyzer.POINT_LIMIT). */
export const ANALYSIS_POINT_LIMIT = 2_000;

/** Categorical colours of the flows on the light theme, in their fixed order (validated palette). */
export const SERIES_LIGHT = ['#257de0', '#f47230', '#00b894', '#f2a600', '#ee7fac', '#008a17', '#6a4ce2', '#ec4647'];
/** The same hues stepped for the dark theme. */
export const SERIES_DARK = ['#338ced', '#e76624', '#00a888', '#d28e05', '#e24d8b', '#0aac23', '#9887ef', '#eb6263'];
/** Flows past the eighth share this grey: the palette never makes up new hues. */
export const OTHER_FLOW_COLOR = '#94a3b8';
/** Failed messages: the critical status colour, always next to its label. */
export const FAILED_COLOR = '#dc3c3d';

/**
 * The colour of each flow, by its place in the recording: it never changes when flows are
 * hidden, so a flow keeps its colour in every chart.
 */
export function flowColors(flows: readonly RecordingFlowInfo[], dark: boolean): Record<string, string> {
  const palette = dark ? SERIES_DARK : SERIES_LIGHT;
  return Object.fromEntries(flows.map((flow, i) => [flow.id, palette[i] ?? OTHER_FLOW_COLOR]));
}

/** A row of the messages-per-second chart: the time and, by flow index (`s0`, `s1`...), its rate. */
export type RateRow = { t: number; failed: number } & Record<string, number>;

/**
 * Rows of the messages-per-second chart: one per interval, each flow under the key `s<i>`
 * (i = its place in {@link ReplayAnalysisRate.flows}), in messages per second.
 */
export function rateRows(rate: ReplayAnalysisRate): RateRow[] {
  const perSecond = 1000 / Math.max(rate.binMs, 1);
  return rate.failed.map((failed, bin) => {
    const row: RateRow = { t: rate.startMs + bin * rate.binMs, failed: failed * perSecond } as RateRow;
    rate.flows.forEach((flow, i) => {
      row[`s${i}`] = (flow.counts[bin] ?? 0) * perSecond;
    });
    return row;
  });
}

/** A row of the variable-over-time chart; empty intervals have no values, so the line breaks. */
export interface VariableRow {
  t: number;
  avg: number | null;
  range: [number, number] | null;
}

/** Rows of the variable-over-time chart: the average and the lowest-highest band of each interval. */
export function variableRows(series: ReplayNumberSeries, rate: ReplayAnalysisRate): VariableRow[] {
  return series.bins.map((bin, i) => ({
    t: rate.startMs + i * rate.binMs,
    avg: bin ? bin.avg : null,
    range: bin ? [bin.min, bin.max] : null,
  }));
}

/** A bar of a histogram. */
export interface HistogramRow {
  from: number;
  to: number;
  count: number;
}

/** Bars of the histogram of a number variable (one bar when every value is the same). */
export function histogramRows(series: ReplayNumberSeries): HistogramRow[] {
  const { min, width, counts } = series.histogram;
  return counts.map((count, i) => ({ from: min + i * width, to: min + (i + 1) * width, count }));
}

/** A bar of the counts of a list, boolean or text variable. */
export interface CategoryRow {
  value: string;
  count: number;
}

/** Bars of the counts of a variable: its most frequent values, then the rest as one "other values" bar. */
export function categoryRows(series: ReplayCategorySeries): CategoryRow[] {
  const rows = series.values.map((value) => ({ value: value.value, count: value.count }));
  return series.others > 0 ? [...rows, { value: 'other values', count: series.others }] : rows;
}

/** Identity of a series: a variable in one flow. */
export function seriesKey(series: { name: string; flowId: string }): string {
  return `${series.flowId}\u0000${series.name}`;
}

/**
 * The name of a series to show: the variable, and its flow when the variable is in several
 * flows (a global one) or more than one flow is analysed.
 */
export function seriesLabel(
  series: { name: string; flowId: string },
  all: readonly { name: string; flowId: string }[],
  flowNames: Record<string, string>,
): string {
  const flows = new Set(all.map((other) => other.flowId));
  return flows.size > 1 ? `${series.name} · ${flowNames[series.flowId] ?? series.flowId}` : series.name;
}

/** Point series of one variable name, geographic ones first. */
export function pointVariables(points: readonly ReplayPointSeries[]): string[] {
  const names: string[] = [];
  [...points].sort((a, b) => Number(b.geographic) - Number(a.geographic)).forEach((series) => {
    if (!names.includes(series.name)) names.push(series.name);
  });
  return names;
}

/** A number with as many decimals as its size needs: `1,234.5`, `21.37`, `0.0042`. */
export function formatNumber(value: number): string {
  const size = Math.abs(value);
  let decimals = 4;
  if (size >= 1000) decimals = 1;
  else if (size >= 1) decimals = 2;
  return value.toLocaleString('en-US', { maximumFractionDigits: decimals });
}

/** A rate: `12.4 msg/s`, or `0.05 msg/s` for slow ones. */
export function formatRate(perSecond: number): string {
  const decimals = perSecond >= 10 ? 1 : 2;
  return `${perSecond.toLocaleString('en-US', { maximumFractionDigits: decimals })} msg/s`;
}
