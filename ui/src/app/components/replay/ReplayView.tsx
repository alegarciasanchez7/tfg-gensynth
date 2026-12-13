import { lazy, Suspense, useState } from 'react';
import { toast } from 'sonner';
import type { RecordingOpened, ReplayAnalysis, ReplayMessage, ReplayStatus } from '../../types';
import type {
  ConnectorPluginDescriptor, GetReplayAnalysisCommandPayload, GetReplayMessagesCommandPayload, ReplayMessagesResponsePayload, StartReplayCommandPayload,
} from '../../core/types';
import type { StartReplayResult } from '../../context/actions/replayActions';
import {
  defaultReplayOptions, invalidOptions, outputConfig, outputsNeedingPassword, startReplayPayload,
  type OutputEdits, type ReplayOptions,
} from '../../core/replayRequest';
import { ReplayHeader } from './ReplayHeader';
import { ReplayLeftPanel } from './ReplayLeftPanel';
import { ReplayControls } from './ReplayControls';
import { ReplayTimeline } from './ReplayTimeline';
import { ReplayFeed } from './ReplayFeed';
import { ReplayMessageDetail } from './ReplayMessageDetail';
import { ReplayOutputDialog } from './ReplayOutputDialog';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '../ui/tabs';
import { Skeleton } from '../ui/skeleton';

// The charts and the map are loaded the first time the Analysis tab opens
const ReplayAnalysisView = lazy(() => import('./analysis/ReplayAnalysisView').then((module) => ({ default: module.ReplayAnalysisView })));

const TAB = 'rounded-none border-0 border-b-2 border-transparent px-3 py-1.5 text-[11px] text-[var(--c-tx3)] '
  + 'data-[state=active]:border-cyan-500 data-[state=active]:bg-transparent data-[state=active]:text-[var(--c-tx1)] '
  + 'data-[state=active]:font-semibold dark:data-[state=active]:bg-transparent dark:data-[state=active]:border-cyan-500 flex-none h-auto';

interface ReplayViewProps {
  recording: RecordingOpened;
  /** The replay running, or the last one; null before the Core tells. */
  status: ReplayStatus | null;
  /** Connectors installed, to edit the outputs. */
  connectors: ConnectorPluginDescriptor[];
  /** Opens another recording. */
  onOpen: () => void;
  /** Closes the recording and goes back to the editor. */
  onBack: () => void;
  fetchPage: (query: GetReplayMessagesCommandPayload) => Promise<ReplayMessagesResponsePayload | null>;
  fetchAnalysis: (query: GetReplayAnalysisCommandPayload) => Promise<ReplayAnalysis | null>;
  onStart: (request: StartReplayCommandPayload) => Promise<StartReplayResult>;
  onPause: () => void;
  onResume: () => void;
  onStop: () => void;
}

/**
 * The replay mode: a recording open instead of the editor, read in the Feed and Analysis tabs and
 * sent again with RERUN. Mount it with
 * the recording path as key, so opening another recording starts with all its flows ticked, the
 * whole range, its own outputs and nothing selected. The changed outputs (passwords included)
 * live only here, in memory.
 */
export function ReplayView({
  recording, status, connectors, onOpen, onBack, fetchPage, fetchAnalysis, onStart, onPause, onResume, onStop,
}: Readonly<ReplayViewProps>) {
  const [shownFlows, setShownFlows] = useState<ReadonlySet<string>>(() => new Set(recording.flows.map((flow) => flow.id)));
  const [selected, setSelected] = useState<ReplayMessage | null>(null);
  const [options, setOptions] = useState<ReplayOptions>(() => defaultReplayOptions(recording));
  const [outputEdits, setOutputEdits] = useState<OutputEdits>({});
  const [editing, setEditing] = useState<string | null>(null);
  // True while the output dialog asks for a password RERUN needs: saving it goes on with RERUN
  const [askedByRerun, setAskedByRerun] = useState(false);

  const state = status?.state ?? 'idle';
  const active = state === 'starting' || state === 'running' || state === 'paused';
  const editingOutput = recording.header.outputs.find((output) => output.id === editing) ?? null;
  const blocked = invalidOptions(options, recording.messages, shownFlows);

  const toggleFlow = (flowId: string) => {
    setShownFlows((previous) => {
      const next = new Set(previous);
      if (next.has(flowId)) next.delete(flowId);
      else next.add(flowId);
      return next;
    });
  };

  const setRange = (fromN: number, toN: number) => setOptions((previous) => ({ ...previous, fromN, toN }));

  const rangeTo = (message: ReplayMessage) => {
    if (!selected) {
      setSelected(message);
      return;
    }
    setRange(Math.min(selected.n, message.n), Math.max(selected.n, message.n));
  };

  const rerun = async (edits: OutputEdits = outputEdits) => {
    const missing = outputsNeedingPassword(recording, shownFlows, edits)[0];
    if (missing) {
      toast.warning(`Output '${missing.name}' needs its password: it is not saved in the recording`);
      setAskedByRerun(true);
      setEditing(missing.id);
      return;
    }
    setAskedByRerun(false);
    const result = await onStart(startReplayPayload(options, shownFlows, edits));
    if (!result.ok && result.passwordFor) {
      setAskedByRerun(true);
      setEditing(result.passwordFor);
    }
  };

  const saveOutput = (config: Record<string, unknown>) => {
    if (!editing) return;
    const edits = { ...outputEdits, [editing]: config };
    setOutputEdits(edits);
    setEditing(null);
    // A password RERUN asked for: go on with the next one, or start the replay
    if (askedByRerun) void rerun(edits);
  };

  const cancelOutput = () => {
    setEditing(null);
    setAskedByRerun(false);
  };

  return (
    <div className="flex flex-col flex-1 min-h-0">
      <ReplayHeader recording={recording} onOpen={onOpen} onBack={onBack} />
      <div className="flex flex-1 min-h-0">
        <ReplayLeftPanel
          recording={recording}
          shownFlows={shownFlows}
          onToggleFlow={toggleFlow}
          outputEdits={outputEdits}
          onEditOutput={active ? undefined : setEditing}
        />
        <main className="flex flex-col flex-1 min-w-0 bg-[var(--c-bg1)]">
          <ReplayControls
            recording={recording}
            options={options}
            onChange={setOptions}
            status={status}
            blocked={blocked}
            onRerun={() => { void rerun(); }}
            onPause={onPause}
            onResume={onResume}
            onStop={onStop}
          />
          <ReplayTimeline
            recording={recording}
            fromN={options.fromN}
            toN={Math.min(options.toN, recording.messages)}
            onRangeChange={setRange}
            currentN={active ? status?.currentN ?? null : null}
            locked={active}
          />
          <Tabs defaultValue="feed" className="flex flex-col flex-1 min-h-0 gap-0">
            <TabsList aria-label="Replay views" className="h-auto w-full justify-start rounded-none bg-transparent p-0 px-3 border-b border-[var(--c-br2)]" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
              <TabsTrigger value="feed" className={TAB}>Feed</TabsTrigger>
              <TabsTrigger value="analysis" className={TAB}>Analysis</TabsTrigger>
            </TabsList>
            <TabsContent value="feed" className="flex flex-col flex-1 min-h-0">
              <ReplayFeed
                recording={recording}
                shownFlows={shownFlows}
                selectedN={selected?.n ?? null}
                onSelect={setSelected}
                onRangeTo={active ? undefined : rangeTo}
                range={{ fromN: options.fromN, toN: options.toN }}
                fetchPage={fetchPage}
              />
            </TabsContent>
            <TabsContent value="analysis" className="flex flex-col flex-1 min-h-0">
              <Suspense fallback={<Skeleton className="flex-1 m-3" aria-busy="true" aria-label="Loading analysis" />}>
                <ReplayAnalysisView
                  recording={recording}
                  range={{ fromN: options.fromN, toN: options.toN }}
                  shownFlows={shownFlows}
                  onToggleFlow={toggleFlow}
                  fetchAnalysis={fetchAnalysis}
                />
              </Suspense>
            </TabsContent>
          </Tabs>
        </main>
        {selected && (
          <ReplayMessageDetail
            recording={recording}
            message={selected}
            onClose={() => setSelected(null)}
            onRangeStart={active ? undefined : (n) => setRange(n, Math.max(n, options.toN))}
            onRangeEnd={active ? undefined : (n) => setRange(Math.min(n, options.fromN), n)}
          />
        )}
      </div>
      <ReplayOutputDialog
        output={editingOutput}
        connector={connectors.find((connector) => connector.pluginId === editingOutput?.technology) ?? null}
        config={editingOutput ? outputConfig(editingOutput, outputEdits) : {}}
        onSave={saveOutput}
        onCancel={cancelOutput}
      />
    </div>
  );
}
