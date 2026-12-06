import { AlertTriangle, KeyRound } from 'lucide-react';
import type { RecordedOutput, RecordingOpened } from '../../types';
import { Checkbox } from '../ui/checkbox';
import { formatDuration, formatFileSize } from '../../core/recordingFiles';
import { formatDateTime, formatInteger } from '../../core/replayFormat';

interface ReplayLeftPanelProps {
  recording: RecordingOpened;
  /** Flows shown in the feed (and, later, sent by the replay). */
  shownFlows: ReadonlySet<string>;
  onToggleFlow: (flowId: string) => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const SECTION_TITLE = 'text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)] mb-1.5';

/** Where an output sends, as far as its recorded settings tell: host and port, queue or folder. */
function outputTarget(output: RecordedOutput): string {
  const config = output.connectorConfig;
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

/**
 * Left side of the replay mode: what the recording holds, its outputs and its flows (untick a
 * flow to hide its messages).
 */
export function ReplayLeftPanel({ recording, shownFlows, onToggleFlow }: Readonly<ReplayLeftPanelProps>) {
  const { header } = recording;
  const dropped = header.results.includes('dropped') ? formatInteger(recording.dropped) : 'not recorded';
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
        <Row label="Sent / Failed" value={`${formatInteger(recording.sent)} / ${formatInteger(recording.failed)}`} />
        <Row label="Dropped" value={dropped} />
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
              </div>
              {outputTarget(output) && (
                <div className="text-[9px] text-[var(--c-tx4)] truncate" title={outputTarget(output)}>{outputTarget(output)}</div>
              )}
              {output.secretFields.length > 0 && (
                <div className="mt-1 flex items-center gap-1 text-[9px] text-amber-600 dark:text-amber-400">
                  <KeyRound size={10} /> Password not saved: asked for to replay
                </div>
              )}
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
        <p className="mt-1.5 text-[9px] text-[var(--c-tx5)]">Unticked flows are hidden.</p>
      </section>
    </aside>
  );
}
