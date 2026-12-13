import { useMemo, useState } from 'react';
import { Area, CartesianGrid, ComposedChart, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { ReplayAnalysis } from '../../../types';
import { formatInteger } from '../../../core/replayFormat';
import { formatNumber, seriesKey, seriesLabel, variableRows, type VariableRow } from '../../../core/replayAnalysis';
import { CustomDropdown } from '../../ui/custom-dropdown';
import { AnalysisCard, EmptyChart, TooltipBox } from './AnalysisCard';
import { AXIS_STROKE, AXIS_TICK, GRID_STROKE, axisClock, tipRow, type ChartTipProps } from './chartStyle';

interface ReplayVariableChartProps {
  analysis: ReplayAnalysis;
  flowNames: Record<string, string>;
  colors: Record<string, string>;
}

const DROPDOWN = 'h-7 min-w-40 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] px-2 text-[11px] text-[var(--c-tx1)] flex items-center justify-between gap-2';

/** A number variable over time: the average of each interval, and its lowest-highest band. */
export function ReplayVariableChart({ analysis, flowNames, colors }: Readonly<ReplayVariableChartProps>) {
  const { numbers } = analysis;
  const [picked, setPicked] = useState<string | null>(null);
  const series = numbers.find((candidate) => seriesKey(candidate) === picked) ?? numbers[0];
  const rows = useMemo(() => (series ? variableRows(series, analysis.rate) : []), [series, analysis.rate]);

  if (!series) {
    return (
      <AnalysisCard title="Variable over time" subtitle="number variables">
        <EmptyChart>No number variables in these messages.</EmptyChart>
      </AnalysisCard>
    );
  }

  const color = colors[series.flowId];
  const label = seriesLabel(series, numbers, flowNames);
  const tooltip = (props: ChartTipProps<VariableRow>) => {
    const row = tipRow(props);
    if (!row || row.avg === null || row.range === null) return null;
    return (
      <TooltipBox
        title={axisClock(row.t)}
        rows={[
          { label: 'average', value: formatNumber(row.avg), color },
          { label: 'lowest · highest', value: `${formatNumber(row.range[0])} · ${formatNumber(row.range[1])}` },
        ]}
      />
    );
  };

  return (
    <AnalysisCard
      title="Variable over time"
      subtitle={`averages of ${formatNumber(analysis.rate.binMs / 1000)} s, band from lowest to highest`}
      controls={numbers.length > 1 && (
        <CustomDropdown
          value={seriesKey(series)}
          onChange={setPicked}
          options={numbers.map((candidate) => ({ value: seriesKey(candidate), label: seriesLabel(candidate, numbers, flowNames) }))}
          triggerClassName={DROPDOWN}
        />
      )}
    >
      <dl className="flex flex-wrap gap-x-4 gap-y-1 m-0 text-[10px] text-[var(--c-tx4)]" aria-label={`Summary of ${label}`}>
        {numbers.length === 1 && <div className="font-semibold text-[var(--c-tx2)]">{label}</div>}
        {([['values', formatInteger(series.count)], ['lowest', formatNumber(series.min)], ['average', formatNumber(series.avg)],
          ['highest', formatNumber(series.max)]] as const).map(([name, value]) => (
          <div key={name} className="flex gap-1">
            <dt>{name}</dt>
            <dd className="m-0 font-semibold text-[var(--c-tx1)]">{value}</dd>
          </div>
        ))}
      </dl>
      <div role="img" aria-label={`${label} over time, from ${formatNumber(series.min)} to ${formatNumber(series.max)}`}>
        <ResponsiveContainer width="100%" height={210}>
          <ComposedChart data={rows} margin={{ top: 8, right: 28, bottom: 0, left: 0 }}>
            <CartesianGrid vertical={false} stroke={GRID_STROKE} />
            <XAxis dataKey="t" type="number" domain={['dataMin', 'dataMax']} tickFormatter={axisClock} tick={AXIS_TICK} stroke={AXIS_STROKE} minTickGap={40} />
            <YAxis tick={AXIS_TICK} stroke={AXIS_STROKE} width={52} tickFormatter={formatNumber} domain={['auto', 'auto']} />
            <Tooltip content={tooltip} cursor={{ stroke: AXIS_STROKE }} />
            {/* Joined over the intervals without values: a flow sending less often than the
                intervals would otherwise draw lone points, which a line without dots hides */}
            <Area dataKey="range" fill={color} fillOpacity={0.15} stroke="none" connectNulls isAnimationActive={false} />
            <Line dataKey="avg" stroke={color} strokeWidth={2} dot={rows.length === 1} connectNulls isAnimationActive={false} />
          </ComposedChart>
        </ResponsiveContainer>
      </div>
    </AnalysisCard>
  );
}
