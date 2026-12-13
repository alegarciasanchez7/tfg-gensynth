import { useMemo, useState } from 'react';
import { Bar, BarChart, CartesianGrid, Cell, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { ReplayAnalysis } from '../../../types';
import { formatInteger } from '../../../core/replayFormat';
import {
  ANALYSIS_SAMPLE_LIMIT, OTHER_FLOW_COLOR, categoryRows, formatNumber, histogramRows, seriesKey, seriesLabel,
  type CategoryRow, type HistogramRow,
} from '../../../core/replayAnalysis';
import { CustomDropdown } from '../../ui/custom-dropdown';
import { AnalysisCard, EmptyChart, TooltipBox } from './AnalysisCard';
import { AXIS_STROKE, AXIS_TICK, GRID_STROKE, tipRow, type ChartTipProps } from './chartStyle';

interface ReplayDistributionChartProps {
  analysis: ReplayAnalysis;
  flowNames: Record<string, string>;
  colors: Record<string, string>;
}

const DROPDOWN = 'h-7 min-w-40 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] px-2 text-[11px] text-[var(--c-tx1)] flex items-center justify-between gap-2';
const NUMBER_PREFIX = 'n:';
const CATEGORY_PREFIX = 'c:';

/** How the values of a variable spread: numbers as a histogram, lists, booleans and texts as counts. */
export function ReplayDistributionChart({ analysis, flowNames, colors }: Readonly<ReplayDistributionChartProps>) {
  const { numbers, categories } = analysis;
  const all = useMemo(() => [...numbers, ...categories], [numbers, categories]);
  const options = [
    ...numbers.map((series) => ({ value: NUMBER_PREFIX + seriesKey(series), label: seriesLabel(series, all, flowNames) })),
    ...categories.map((series) => ({ value: CATEGORY_PREFIX + seriesKey(series), label: seriesLabel(series, all, flowNames) })),
  ];
  const [picked, setPicked] = useState<string | null>(null);
  const value = options.some((option) => option.value === picked) ? picked : options[0]?.value;

  const controls = options.length > 1 && value && (
    <CustomDropdown value={value} onChange={setPicked} options={options} triggerClassName={DROPDOWN} />
  );
  const title = 'Distribution of values';
  const subtitle = 'numbers as histograms, lists, booleans and texts as counts';

  if (!value) {
    return (
      <AnalysisCard title={title} subtitle={subtitle}>
        <EmptyChart>No number, list, boolean or text variables in these messages.</EmptyChart>
      </AnalysisCard>
    );
  }
  const number = value.startsWith(NUMBER_PREFIX)
    ? numbers.find((series) => NUMBER_PREFIX + seriesKey(series) === value) ?? null
    : null;
  const category = categories.find((series) => CATEGORY_PREFIX + seriesKey(series) === value) ?? null;
  const series = number ?? category;
  const label = series ? seriesLabel(series, all, flowNames) : '';
  const color = series ? colors[series.flowId] : OTHER_FLOW_COLOR;

  return (
    <AnalysisCard title={title} subtitle={subtitle} controls={controls}>
      {options.length === 1 && <div className="text-[10px] font-semibold text-[var(--c-tx2)]">{label}</div>}
      {number && <Histogram rows={histogramRows(number)} color={color} label={label} />}
      {number?.histogram.sampled && (
        <p className="m-0 text-[10px] text-[var(--c-tx4)]">
          Drawn from {formatInteger(ANALYSIS_SAMPLE_LIMIT)} of its {formatInteger(number.count)} values, taken evenly.
        </p>
      )}
      {category && <Counts rows={categoryRows(category)} color={color} label={label} />}
    </AnalysisCard>
  );
}

function Histogram({ rows, color, label }: Readonly<{ rows: HistogramRow[]; color: string; label: string }>) {
  const data = rows.map((row) => ({ ...row, name: formatNumber(row.from) }));
  const tooltip = (props: ChartTipProps<HistogramRow>) => {
    const row = tipRow(props);
    if (!row) return null;
    const range = row.to > row.from ? `${formatNumber(row.from)} to ${formatNumber(row.to)}` : formatNumber(row.from);
    return <TooltipBox title={range} rows={[{ label: 'values', value: formatInteger(row.count), color }]} />;
  };
  return (
    <div role="img" aria-label={`Histogram of ${label}`}>
      <ResponsiveContainer width="100%" height={210}>
        <BarChart data={data} margin={{ top: 8, right: 10, bottom: 0, left: 0 }} barCategoryGap={2}>
          <CartesianGrid vertical={false} stroke={GRID_STROKE} />
          <XAxis dataKey="name" tick={AXIS_TICK} stroke={AXIS_STROKE} minTickGap={16} />
          <YAxis tick={AXIS_TICK} stroke={AXIS_STROKE} width={44} allowDecimals={false} tickFormatter={formatInteger} />
          <Tooltip content={tooltip} cursor={{ fill: 'var(--c-bg5)' }} />
          <Bar dataKey="count" fill={color} radius={[4, 4, 0, 0]} isAnimationActive={false} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}

function Counts({ rows, color, label }: Readonly<{ rows: CategoryRow[]; color: string; label: string }>) {
  const others = rows[rows.length - 1]?.value === 'other values';
  const tooltip = (props: ChartTipProps<CategoryRow>) => {
    const row = tipRow(props);
    return row ? <TooltipBox title={row.value} rows={[{ label: 'times', value: formatInteger(row.count), color }]} /> : null;
  };
  return (
    <div role="img" aria-label={`Counts of the values of ${label}`}>
      <ResponsiveContainer width="100%" height={Math.max(90, rows.length * 22 + 24)}>
        <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 16, bottom: 0, left: 0 }} barCategoryGap={2}>
          <CartesianGrid horizontal={false} stroke={GRID_STROKE} />
          <XAxis type="number" tick={AXIS_TICK} stroke={AXIS_STROKE} allowDecimals={false} tickFormatter={formatInteger} />
          <YAxis type="category" dataKey="value" tick={AXIS_TICK} stroke={AXIS_STROKE} width={110} interval={0} />
          <Tooltip content={tooltip} cursor={{ fill: 'var(--c-bg5)' }} />
          <Bar dataKey="count" radius={[0, 4, 4, 0]} isAnimationActive={false}>
            {rows.map((row, i) => (
              <Cell key={row.value} fill={others && i === rows.length - 1 ? OTHER_FLOW_COLOR : color} />
            ))}
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}
