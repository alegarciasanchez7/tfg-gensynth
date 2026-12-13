import { AlertTriangle, KeyRound, Pencil } from 'lucide-react';
import type { RecordedOutput, RecordingOpened, RecordingResult } from '../../types';
import { Checkbox } from '../ui/checkbox';
import { formatDuration, formatFileSize } from '../../core/recordingFiles';
import { formatDateTime, formatInteger } from '../../core/replayFormat';
import { needsPassword, outputConfig, type OutputEdits } from '../../core/replayRequest';

interface ReplayLeftPanelProps {
  recording: RecordingOpened;
  /** Flows shown in the feed and sent by the replay. */
  shownFlows: ReadonlySet<string>;
  onToggleFlow: (flowId: string) => void;
  /** Settings of the outputs changed for the replay (passwords included). */
  outputEdits: OutputEdits;
  /** Opens the settings of an output; missing while the replay runs. */
  onEditOutput?: (outputId: string) => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const SECTION_TITLE = 'text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)] mb-1.5';

/** Where an output sends, as far as its settings tell: host and port, queue or folder. */
function outputTarget(config: Record<string, unknown>): string {
  const parts = ['host', 'port', 'queue', 'exchange', 'topic', 'outputDir', 'path']
    .map((key) => config[key])
    .filter((value) => typeof value === 'string' || typeof value === 'number')
    .map(String);
  return parts.join(' · ');
}

function Row({ label, value, title }: Readonly<{ label: string; value: string; title?: string }>) {
  return (
    <div className="flex justify-between gap-2 text-[10px] py-0.5">
      <span className="text-[var(--c-tx4)] shrink-0">{label}</span>
      <span className="text-[var(--c-tx1)] text-right truncate" title={title}>{value}</span>
    </div>
  );
}

/** True when a setting other than a password differs from the recorded one. */
function changedFromRecording(output: RecordedOutput, edits: OutputEdits): boolean {
  const edited = edits[output.id];
  if (!edited) return false;
  return Object.entries(edited).some(([key, value]) =>
    !output.secretFields.includes(key) && JSON.stringify(value) !== JSON.stringify(output.connectorConfig[key]));
}

/** What the replay still needs from an output: its password, or nothing. */
function OutputNotes({ output, edits }: Readonly<{ output: RecordedOutput; edits: OutputEdits }>) {
  const changed = changedFromRecording(output, edits);
  let password = null;
  if (output.secretFields.length > 0) {
    password = needsPassword(output, edits)
      ? <span className="flex items-center gap-1 text-amber-600 dark:text-amber-400"><KeyRound size={10} /> Password needed: not saved in the file</span>
      : <span className="flex items-center gap-1 text-emerald-600 dark:text-emerald-400"><KeyRound size={10} /> Password given (not saved)</span>;
  }
  if (!password && !changed) return null;
  return (
    <div className="mt-1 flex flex-col gap-0.5 text-[9px]">
      {password}
      {changed && <span className="text-cyan-700 dark:text-cyan-400">changed from the recording</span>}
    </div>
  );
}

/**
 * Left side of the replay mode: what the recording holds, its outputs (edit the copy the
 * replay sends to) and its flows (untick a flow to hide its messages and not send them).
 */
export function ReplayLeftPanel({ recording, shownFlows, onToggleFlow, outputEdits, onEditOutput }: Readonly<ReplayLeftPanelProps>) {
  const { header } = recording;
  // A result left out of the recording has no count: it says so instead of showing 0
  const count = (result: RecordingResult, value: number) => (header.results.includes(result) ? formatInteger(value) : 'not recorded');
  const startedAt = header.startedAt ?? recording.firstTime;
  return (
    <aside
      className="w-60 shrink-0 overflow-y-auto border-r border-[var(--c-br2)] bg-[var(--c-bg2)] p-3 flex flex-col gap-4"
      style={MONO}
      aria-label="Recording"
    >
      <section>
        <h2 className={SECTION_TITLE}>Recording</h2>
        <Row label="Started" value={startedAt ? formatDateTime(startedAt) : '—'} />
        <Row label="Duration" value={formatDuration(recording.durationMs)} />
        <Row label="Messages" value={formatInteger(recording.messages)} />
        <Row label="Sent / Failed" value={`${count('sent', recording.sent)} / ${count('failed', recording.failed)}`} />
        <Row label="Dropped" value={count('dropped', recording.dropped)} />
        <Row label="Size" value={`${formatFileSize(recording.bytes)} (.gsrec)`} />
        {header.gensynth && <Row label="Recorded with" value={`GenSynth ${header.gensynth}`} />}
        {!recording.complete && (
          <p className="mt-2 flex gap-1.5 rounded border border-amber-500/40 bg-amber-500/10 px-2 py-1.5 text-[10px] text-amber-600 dark:text-amber-400">
            <AlertTriangle size={12} className="shrink-0 mt-px" />
            GenSynth closed while recording: the file ends at its last complete message.
          </p>
        )}
      </section>

      <section>
        <h2 className={SECTION_TITLE}>Outputs</h2>
        <ul className="flex flex-col gap-2">
          {header.outputs.map((output) => (
            <li key={output.id} className="rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] px-2 py-1.5">
              <div className="flex items-center gap-1.5 text-[11px] text-[var(--c-tx1)]">
                <span className="truncate">{output.name}</span>
                <span className="ml-auto px-1 rounded border border-[var(--c-br2)] text-[8px] uppercase tracking-wider text-[var(--c-tx4)] shrink-0">
                  {output.technology}
                </span>
                {onEditOutput && (
                  <button
                    type="button"
                    aria-label={`Edit output ${output.name}`}
                    title="Settings and password for the replay"
                    onClick={() => onEditOutput(output.id)}
                    className="p-0.5 rounded text-[var(--c-tx4)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)] shrink-0"
                  >
                    <Pencil size={11} />
                  </button>
                )}
              </div>
              {outputTarget(outputConfig(output, outputEdits)) && (
                <div className="text-[9px] text-[var(--c-tx4)] truncate" title={outputTarget(outputConfig(output, outputEdits))}>
                  {outputTarget(outputConfig(output, outputEdits))}
                </div>
              )}
              <OutputNotes output={output} edits={outputEdits} />
            </li>
          ))}
          {header.outputs.length === 0 && <li className="text-[10px] text-[var(--c-tx4)]">No outputs</li>}
        </ul>
      </section>

      <section>
        <h2 className={SECTION_TITLE}>Flows</h2>
        <ul className="flex flex-col gap-1">
          {recording.flows.map((flow) => {
            const id = `replay-flow-${flow.id}`;
            return (
              <li key={flow.id} className="flex items-center gap-2 text-[11px]">
                <Checkbox id={id} checked={shownFlows.has(flow.id)} onCheckedChange={() => onToggleFlow(flow.id)} />
                <label htmlFor={id} className="flex-1 min-w-0 truncate text-[var(--c-tx2)] cursor-pointer">{flow.name}</label>
                <span className="text-[10px] text-[var(--c-tx4)] shrink-0">{formatInteger(flow.messages)}</span>
              </li>
            );
          })}
        </ul>
        <p className="mt-1.5 text-[9px] text-[var(--c-tx5)]">Unticked flows are hidden and not replayed.</p>
      </section>
    </aside>
  );
}
