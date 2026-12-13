import { useEffect, useMemo, useState } from 'react';
import type { RecordingOpened, ReplayAnalysis } from '../../../types';
import type { GetReplayAnalysisCommandPayload } from '../../../core/types';
import { formatDuration } from '../../../core/recordingFiles';
import { formatInteger } from '../../../core/replayFormat';
import { flowColors, formatNumber, formatRate } from '../../../core/replayAnalysis';
import { useDarkTheme } from '../../workspace/variables/config/canvasPalette';
import { Segmented } from '../Segmented';
import { EmptyChart } from './AnalysisCard';
import { ReplayRateChart } from './ReplayRateChart';
import { ReplayVariableChart } from './ReplayVariableChart';
import { ReplayDistributionChart } from './ReplayDistributionChart';
import { ReplayRoutes } from './ReplayRoutes';

interface ReplayAnalysisViewProps {
  recording: RecordingOpened;
  /** The range of the replay (RERUN), offered as the data to analyse. */
  range: { fromN: number; toN: number };
  /** Flows ticked in the left panel: the ones analysed. */
  shownFlows: ReadonlySet<string>;
  onToggleFlow: (flowId: string) => void;
  fetchAnalysis: (query: GetReplayAnalysisCommandPayload) => Promise<ReplayAnalysis | null>;
}

type Source = 'all' | 'range';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const LABEL = 'text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)]';

/** The analysis received for a query (null when it could not be read). */
interface Received {
  key: string;
  analysis: ReplayAnalysis | null;
}

/**
 * The Analysis tab of the replay mode: totals and charts of the messages of the whole recording,
 * or of the replay range, for the flows ticked. The Core works them out; while a new analysis
 * comes, the previous one stays, faded.
 */
export function ReplayAnalysisView({ recording, range, shownFlows, onToggleFlow, fetchAnalysis }: Readonly<ReplayAnalysisViewProps>) {
  const [source, setSource] = useState<Source>('all');
  const [received, setReceived] = useState<Received | null>(null);
  const dark = useDarkTheme();
  const colors = useMemo(() => flowColors(recording.flows, dark), [recording.flows, dark]);
  const flowNames = useMemo(() => Object.fromEntries(recording.flows.map((flow) => [flow.id, flow.name])), [recording.flows]);

  const flows = recording.flows.filter((flow) => shownFlows.has(flow.id)).map((flow) => flow.id);
  const toN = Math.min(range.toN, recording.messages);
  const query: GetReplayAnalysisCommandPayload = source === 'all' ? { fromN: 1, flows } : { fromN: range.fromN, toN, flows };
  const key = JSON.stringify(query);

  useEffect(() => {
    const asked = JSON.parse(key) as GetReplayAnalysisCommandPayload;
    // No flow ticked: nothing to ask (an empty list would mean every flow)
    if (asked.flows?.length === 0) return undefined;
    let current = true;
    void fetchAnalysis(asked).then((analysis) => {
      if (current) setReceived({ key, analysis });
    });
    return () => { current = false; };
  }, [key, fetchAnalysis]);

  const loading = received?.key !== key;
  const analysis = received?.analysis ?? null;

  return (
    <div className="flex flex-col gap-3.5 px-4 py-3.5 min-h-0 overflow-y-auto" style={MONO}>
      <div className="flex flex-wrap items-center gap-3.5 text-[11px] text-[var(--c-tx3)]">
        <span className={LABEL}>Data from</span>
        <Segmented<Source>
          label="Data from"
          items={[
            { value: 'all', text: 'Whole recording' },
            { value: 'range', text: `Replay range #${formatInteger(range.fromN)}–#${formatInteger(toN)}` },
          ]}
          value={source}
          onPick={setSource}
        />
        <span className={`${LABEL} ml-2`}>Flows</span>
        {recording.flows.map((flow) => {
          const shown = shownFlows.has(flow.id);
          return (
            <button
              key={flow.id}
              type="button"
              aria-pressed={shown}
              onClick={() => onToggleFlow(flow.id)}
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] transition-all ${shown
                ? 'border-cyan-500/50 bg-cyan-500/10 font-semibold text-[var(--c-tx1)]'
                : 'border-[var(--c-br1)] text-[var(--c-tx4)] hover:bg-[var(--c-bg5)]'}`}
            >
              <span className="inline-block w-2 h-2 rounded-full" style={{ background: shown ? colors[flow.id] : 'var(--c-br3)' }} />
              {flow.name}
            </button>
          );
        })}
        {loading && flows.length > 0 && <span role="status" className="text-[10px] text-[var(--c-tx4)]">Reading the messages…</span>}
      </div>

      {flows.length === 0 && <EmptyChart>Tick a flow, here or in the left panel, to analyse its messages.</EmptyChart>}
      {flows.length > 0 && !loading && analysis === null && (
        <EmptyChart>The analysis could not be read. Change the data or the flows to try again.</EmptyChart>
      )}
      {flows.length > 0 && analysis && (
        <div className={`flex flex-col gap-3.5 transition-opacity ${loading ? 'opacity-50' : ''}`} aria-busy={loading}>
          <Tiles analysis={analysis} recording={recording} />
          {analysis.messages === 0
            ? <EmptyChart>No messages of these flows in this range.</EmptyChart>
            : (
              <div className="grid grid-cols-1 2xl:grid-cols-2 gap-3.5">
                <ReplayRateChart analysis={analysis} flowNames={flowNames} colors={colors} />
                <ReplayVariableChart analysis={analysis} flowNames={flowNames} colors={colors} />
                <ReplayDistributionChart analysis={analysis} flowNames={flowNames} colors={colors} />
                <ReplayRoutes analysis={analysis} flowNames={flowNames} colors={colors} />
              </div>
            )}
        </div>
      )}
    </div>
  );
}

/** The headline numbers of the analysis. */
function Tiles({ analysis, recording }: Readonly<{ analysis: ReplayAnalysis; recording: RecordingOpened }>) {
  const outputName = (id: string) => recording.header.outputs.find((output) => output.id === id)?.name ?? id;
  const flowIds = new Set(analysis.rate.flows.map((flow) => flow.flowId));
  const outputIds = [...new Set(recording.flows
    .filter((flow) => flowIds.has(flow.id) && flow.outputId)
    .map((flow) => flow.outputId as string))];
  const failedOutputs = Object.keys(analysis.failedByOutput).map(outputName);
  const failedShare = analysis.messages > 0 ? (analysis.failed / analysis.messages) * 100 : 0;
  const sentText = analysis.dropped > 0
    ? `${formatInteger(analysis.sent)} sent · ${formatInteger(analysis.dropped)} dropped`
    : `${formatInteger(analysis.sent)} sent`;

  const tiles = [
    { name: 'Messages', value: formatInteger(analysis.messages), note: `${sentText} · over ${formatDuration(analysis.durationMs)}` },
    { name: 'Average rate', value: formatRate(analysis.averagePerSecond), note: `peak ${formatRate(analysis.peakPerSecond)}` },
    {
      name: 'Failed',
      value: formatInteger(analysis.failed),
      note: analysis.failed > 0 ? `${formatNumber(failedShare)}% · output ${failedOutputs.join(', ')}` : 'none',
      alert: analysis.failed > 0,
    },
    { name: 'Flows · Outputs', value: `${flowIds.size} · ${outputIds.length}`, note: outputIds.map(outputName).join(', ') || 'no outputs' },
  ];

  return (
    <dl className="grid grid-cols-[repeat(auto-fit,minmax(170px,1fr))] gap-3 m-0">
      {tiles.map((tile) => (
        <div key={tile.name} className="rounded-md border border-[var(--c-br2)] bg-[var(--c-bg2)] px-3.5 py-2.5">
          <dt className={LABEL}>{tile.name}</dt>
          <dd className={`m-0 mt-1 text-xl font-bold ${tile.alert ? 'text-red-700 dark:text-red-400' : 'text-[var(--c-tx1)]'}`}>{tile.value}</dd>
          <dd className="m-0 text-[10px] text-[var(--c-tx4)] truncate" title={tile.note}>{tile.note}</dd>
        </div>
      ))}
    </dl>
  );
}
