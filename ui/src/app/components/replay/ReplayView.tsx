import { useState } from 'react';
import { toast } from 'sonner';
import type { RecordingOpened, ReplayMessage, ReplayStatus } from '../../types';
import type {
  ConnectorPluginDescriptor, GetReplayMessagesCommandPayload, ReplayMessagesResponsePayload, StartReplayCommandPayload,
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
  onStart: (request: StartReplayCommandPayload) => Promise<StartReplayResult>;
  onPause: () => void;
  onResume: () => void;
  onStop: () => void;
}

/**
 * The replay mode: a recording open instead of the editor, sent again with RERUN. Mount it with
 * the recording path as key, so opening another recording starts with all its flows ticked, the
 * whole range, its own outputs and nothing selected. The changed outputs (passwords included)
 * live only here, in memory.
 */
export function ReplayView({
  recording, status, connectors, onOpen, onBack, fetchPage, onStart, onPause, onResume, onStop,
}: Readonly<ReplayViewProps>) {
  const [shownFlows, setShownFlows] = useState<ReadonlySet<string>>(() => new Set(recording.flows.map((flow) => flow.id)));
  const [selected, setSelected] = useState<ReplayMessage | null>(null);
  const [options, setOptions] = useState<ReplayOptions>(() => defaultReplayOptions(recording));
  const [outputEdits, setOutputEdits] = useState<OutputEdits>({});
  const [editing, setEditing] = useState<string | null>(null);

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

  const rerun = async () => {
    const missing = outputsNeedingPassword(recording, shownFlows, outputEdits)[0];
    if (missing) {
      toast.warning(`Output '${missing.name}' needs its password: it is not saved in the recording`);
      setEditing(missing.id);
      return;
    }
    const result = await onStart(startReplayPayload(options, shownFlows, outputEdits));
    if (!result.ok && result.passwordFor) setEditing(result.passwordFor);
  };

  const saveOutput = (config: Record<string, unknown>) => {
    if (editing) setOutputEdits((previous) => ({ ...previous, [editing]: config }));
    setEditing(null);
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
          <ReplayFeed
            recording={recording}
            shownFlows={shownFlows}
            selectedN={selected?.n ?? null}
            onSelect={setSelected}
            onRangeTo={active ? undefined : rangeTo}
            range={{ fromN: options.fromN, toN: options.toN }}
            fetchPage={fetchPage}
          />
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
        onCancel={() => setEditing(null)}
      />
    </div>
  );
}
