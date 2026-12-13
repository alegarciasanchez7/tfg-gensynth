import { useMemo } from 'react';
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { ReplayAnalysis } from '../../../types';
import { FAILED_COLOR, formatNumber, formatRate, rateRows, type RateRow } from '../../../core/replayAnalysis';
import { AnalysisCard, ChartLegend, TooltipBox } from './AnalysisCard';
import { AXIS_STROKE, AXIS_TICK, GRID_STROKE, axisClock, tipRow, type ChartTipProps } from './chartStyle';

interface ReplayRateChartProps {
  analysis: ReplayAnalysis;
  flowNames: Record<string, string>;
  colors: Record<string, string>;
}

/** Messages per second of each flow over time, and the failed ones. */
export function ReplayRateChart({ analysis, flowNames, colors }: Readonly<ReplayRateChartProps>) {
  const rows = useMemo(() => rateRows(analysis.rate), [analysis.rate]);
  const flows = analysis.rate.flows;
  const showFailed = analysis.failed > 0;
  const legend = [
    ...flows.map((flow) => ({ label: flowNames[flow.flowId] ?? flow.flowId, color: colors[flow.flowId] })),
    ...(showFailed ? [{ label: 'failed', color: FAILED_COLOR, dashed: true }] : []),
  ];
  const seconds = analysis.rate.binMs / 1000;
  // A recording shorter than one interval has one point, which a line alone does not draw
  const dot = rows.length === 1;

  const tooltip = (props: ChartTipProps<RateRow>) => {
    const row = tipRow(props);
    if (!row) return null;
    return (
      <TooltipBox
        title={axisClock(row.t)}
        rows={[
          ...flows.map((flow, i) => ({
            label: flowNames[flow.flowId] ?? flow.flowId, value: formatRate(row[`s${i}`]), color: colors[flow.flowId],
          })),
          ...(showFailed ? [{ label: 'failed', value: formatRate(row.failed), color: FAILED_COLOR, dashed: true }] : []),
        ]}
      />
    );
  };

  return (
    <AnalysisCard title="Messages per second" subtitle={`per flow · ${formatNumber(seconds)} s intervals`}>
      {legend.length > 1 && <ChartLegend items={legend} />}
      <div role="img" aria-label={`Messages per second over time: ${formatRate(analysis.averagePerSecond)} on average, peak ${formatRate(analysis.peakPerSecond)}`}>
        <ResponsiveContainer width="100%" height={210}>
          <LineChart data={rows} margin={{ top: 8, right: 28, bottom: 0, left: 0 }}>
            <CartesianGrid vertical={false} stroke={GRID_STROKE} />
            <XAxis dataKey="t" type="number" domain={['dataMin', 'dataMax']} tickFormatter={axisClock} tick={AXIS_TICK} stroke={AXIS_STROKE} minTickGap={40} />
            <YAxis tick={AXIS_TICK} stroke={AXIS_STROKE} width={44} tickFormatter={formatNumber} allowDecimals />
            <Tooltip content={tooltip} cursor={{ stroke: AXIS_STROKE }} />
            {flows.map((flow, i) => (
              <Line key={flow.flowId} dataKey={`s${i}`} stroke={colors[flow.flowId]} strokeWidth={2} dot={dot} isAnimationActive={false} />
            ))}
            {showFailed && (
              <Line dataKey="failed" stroke={FAILED_COLOR} strokeWidth={2} strokeDasharray="4 3" dot={dot} isAnimationActive={false} />
            )}
          </LineChart>
        </ResponsiveContainer>
      </div>
    </AnalysisCard>
  );
}
