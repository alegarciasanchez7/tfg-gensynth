import { Pause, Play, Square, Repeat } from 'lucide-react';
import type { RecordingOpened, RecordingResult, ReplayStatus } from '../../types';
import { Checkbox } from '../ui/checkbox';
import { formatDuration } from '../../core/recordingFiles';
import { formatInteger } from '../../core/replayFormat';
import { PACE_FACTORS, estimatedPassMs, type ReplayOptions } from '../../core/replayRequest';

interface ReplayControlsProps {
  recording: RecordingOpened;
  options: ReplayOptions;
  onChange: (options: ReplayOptions) => void;
  /** The replay running, or the last one; null before the Core tells. */
  status: ReplayStatus | null;
  /** Why RERUN cannot start, or null. */
  blocked: string | null;
  onRerun: () => void;
  onPause: () => void;
  onResume: () => void;
  onStop: () => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const LABEL = 'text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)]';
const BUTTON = 'flex items-center gap-1.5 px-2.5 py-1.5 rounded border border-[var(--c-br1)] text-[11px] text-[var(--c-tx2)] '
  + 'hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-40 disabled:pointer-events-none';
const NUMBER = 'h-7 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] px-1.5 text-[11px] text-[var(--c-tx1)]';
const RESULT_LABEL: Record<RecordingResult, string> = { sent: 'Sent', failed: 'Failed', dropped: 'Dropped' };
const ALL_RESULTS: RecordingResult[] = ['sent', 'failed', 'dropped'];

/** A row of buttons where one is chosen. */
function Segmented<T extends string | number>({ label, items, value, onPick }: Readonly<{
  label: string;
  items: { value: T; text: string }[];
  value: T;
  onPick: (value: T) => void;
}>) {
  return (
    <div role="group" aria-label={label} className="inline-flex rounded border border-[var(--c-br1)] overflow-hidden">
      {items.map((item) => (
        <button
          key={item.value}
          type="button"
          aria-pressed={item.value === value}
          onClick={() => onPick(item.value)}
          className={`px-2 py-1 text-[11px] border-r last:border-r-0 border-[var(--c-br1)] transition-all ${item.value === value
            ? 'bg-cyan-500/15 text-cyan-700 dark:text-cyan-300 font-semibold'
            : 'text-[var(--c-tx3)] hover:bg-[var(--c-bg5)]'}`}
        >
          {item.text}
        </button>
      ))}
    </div>
  );
}

/** A whole number field: an empty or invalid value is kept as 0, so the controls can explain it. */
function NumberField({ label, value, onChange, width = 'w-20' }: Readonly<{
  label: string; value: number; onChange: (value: number) => void; width?: string;
}>) {
  return (
    <input
      type="number"
      aria-label={label}
      min={1}
      value={Number.isFinite(value) && value > 0 ? value : ''}
      onChange={(event) => onChange(event.target.value === '' ? 0 : Number(event.target.value))}
      className={`${NUMBER} ${width}`}
    />
  );
}

const STATE_TEXT: Record<ReplayStatus['state'], string> = {
  idle: '', starting: 'OPENING OUTPUTS', running: 'REPLAYING', paused: 'PAUSED', finished: 'FINISHED', stopped: 'STOPPED', error: 'ERROR',
};

const STATE_CLASS: Record<ReplayStatus['state'], string> = {
  idle: '',
  starting: 'border-cyan-500/40 bg-cyan-500/10 text-cyan-700 dark:text-cyan-300',
  running: 'border-emerald-500/40 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300',
  paused: 'border-amber-500/40 bg-amber-500/10 text-amber-700 dark:text-amber-300',
  finished: 'border-[var(--c-br2)] bg-[var(--c-bg3)] text-[var(--c-tx2)]',
  stopped: 'border-[var(--c-br2)] bg-[var(--c-bg3)] text-[var(--c-tx2)]',
  error: 'border-red-500/40 bg-red-500/10 text-red-700 dark:text-red-300',
};

/** The progress line of the replay running, or of the last one. */
function Progress({ status }: Readonly<{ status: ReplayStatus }>) {
  const total = status.toN - status.fromN + 1;
  const done = status.currentN >= status.fromN ? status.currentN - status.fromN + 1 : 0;
  const percent = total > 0 ? Math.min(100, Math.round((done / total) * 100)) : 0;
  const passes = status.passes === null ? `${status.pass} (until stopped)` : `${status.pass} of ${status.passes}`;
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-1 px-3 py-1.5 border-b border-[var(--c-br2)] text-[10px] text-[var(--c-tx3)]" role="status" aria-label="Replay progress">
      <span className={`px-1.5 py-0.5 rounded border text-[9px] font-bold tracking-wider ${STATE_CLASS[status.state]}`}>{STATE_TEXT[status.state]}</span>
      <span>Pass <b className="text-[var(--c-tx1)]">{passes}</b></span>
      <span>#<b className="text-[var(--c-tx1)]">{formatInteger(status.currentN)}</b> of #{formatInteger(status.toN)}</span>
      <div aria-hidden="true" className="flex-[1_1_160px] h-1.5 rounded bg-[var(--c-bg5)] overflow-hidden">
        <div className="h-full bg-cyan-500 transition-all" style={{ width: `${percent}%` }} />
      </div>
      {status.state === 'running' && <span><b className="text-[var(--c-tx1)]">{formatInteger(Math.round(status.perSecond))}</b> msg/s</span>}
      <span><b className="text-[var(--c-tx1)]">{formatInteger(status.sent)}</b> sent</span>
      <span className={status.failed > 0 ? 'text-red-600 dark:text-red-400' : ''}><b>{formatInteger(status.failed)}</b> failed</span>
      {status.outputDir && <span className="truncate max-w-[22rem]" title={status.outputDir}>Files: {status.outputDir}</span>}
      {status.error && <span className="basis-full text-red-600 dark:text-red-400">{status.error}</span>}
    </div>
  );
}

/**
 * RERUN bar of the replay mode: send the recording again, with its speed, range, repeat and
 * the results to send, and the progress of the replay.
 */
export function ReplayControls({
  recording, options, onChange, status, blocked, onRerun, onPause, onResume, onStop,
}: Readonly<ReplayControlsProps>) {
  const state = status?.state ?? 'idle';
  const active = state === 'starting' || state === 'running' || state === 'paused';
  const set = (change: Partial<ReplayOptions>) => onChange({ ...options, ...change });
  const recorded = recording.header.results;
  const pass = estimatedPassMs(recording, options);
  const rangeSize = options.toN >= options.fromN ? options.toN - options.fromN + 1 : 0;

  const toggleResult = (result: RecordingResult) => {
    const next = options.results.includes(result)
      ? options.results.filter((r) => r !== result)
      : ALL_RESULTS.filter((r) => r === result || options.results.includes(r));
    set({ results: next });
  };

  return (
    <div style={MONO} className="shrink-0">
      <div className="flex flex-wrap items-end gap-x-5 gap-y-3 px-3 py-2.5 border-b border-[var(--c-br2)] bg-[var(--c-bg2)]">
        <div className="flex items-end gap-1.5">
          <button
            type="button"
            onClick={onRerun}
            disabled={active || blocked !== null}
            title={blocked ?? 'Send the messages of the range again'}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded border border-cyan-600 bg-cyan-600 text-white text-[11px] font-bold hover:bg-cyan-700 disabled:opacity-40 disabled:pointer-events-none"
          >
            <Play size={12} fill="currentColor" /> RERUN
          </button>
          {state === 'paused' ? (
            <button type="button" aria-label="Resume" title="Resume" onClick={onResume} className={BUTTON}><Play size={12} /></button>
          ) : (
            <button type="button" aria-label="Pause" title="Pause" onClick={onPause} disabled={state !== 'running'} className={BUTTON}><Pause size={12} /></button>
          )}
          <button type="button" aria-label="Stop" title="Stop" onClick={onStop} disabled={!active} className={`${BUTTON} text-red-600 dark:text-red-400`}>
            <Square size={12} />
          </button>
        </div>

        <fieldset disabled={active} className="contents">
          <div className="flex flex-col gap-1">
            <span className={LABEL}>Speed</span>
            <div className="flex flex-wrap items-center gap-1.5">
              <Segmented
                label="Speed mode"
                items={[{ value: 'pace', text: 'Original pace' }, { value: 'rate', text: 'Fixed rate' }]}
                value={options.speedMode}
                onPick={(speedMode) => set({ speedMode })}
              />
              {options.speedMode === 'pace' ? (
                <Segmented<number | 'max'>
                  label="Times the original pace"
                  items={[...PACE_FACTORS.map((factor) => ({ value: factor, text: `×${factor}` })), { value: 'max', text: 'Max' }]}
                  value={options.factor}
                  onPick={(factor) => set({ factor })}
                />
              ) : (
                <span className="flex items-center gap-1.5 text-[11px] text-[var(--c-tx3)]">
                  <NumberField label="Messages per second" value={options.rate} onChange={(rate) => set({ rate })} /> msg/s
                </span>
              )}
            </div>
          </div>

          <div className="flex flex-col gap-1">
            <span className={LABEL}>Range</span>
            <div className="flex items-center gap-1.5 text-[11px] text-[var(--c-tx3)]">
              #<NumberField label="From message" value={options.fromN} onChange={(fromN) => set({ fromN })} />
              –#<NumberField label="To message" value={options.toN} onChange={(toN) => set({ toN })} />
              <span className="text-[10px] text-[var(--c-tx4)]">{formatInteger(rangeSize)} msgs</span>
              <button
                type="button"
                onClick={() => set({ fromN: 1, toN: Math.max(recording.messages, 1) })}
                className={`${BUTTON} px-2 py-1 text-[10px]`}
              >
                All
              </button>
            </div>
          </div>

          <div className="flex flex-col gap-1">
            <span className={LABEL}>Repeat</span>
            <div className="flex items-center gap-1.5">
              <Segmented
                label="Repeat"
                items={[{ value: 'once', text: 'Once' }, { value: 'times', text: 'N times' }, { value: 'forever', text: '∞ Forever' }]}
                value={options.repeat}
                onPick={(repeat) => set({ repeat })}
              />
              {options.repeat === 'times' && (
                <NumberField label="Times" value={options.times} onChange={(times) => set({ times })} width="w-14" />
              )}
            </div>
          </div>

          <div className="flex flex-col gap-1">
            <span className={LABEL}>Send</span>
            <div className="flex items-center gap-3 h-7">
              {ALL_RESULTS.map((result) => {
                const id = `replay-send-${result}`;
                const available = recorded.includes(result);
                return (
                  <span key={result} className={`flex items-center gap-1.5 text-[11px] ${available ? 'text-[var(--c-tx2)]' : 'text-[var(--c-tx5)]'}`}
                    title={available ? undefined : 'Not recorded in this file'}>
                    <Checkbox id={id} disabled={!available} checked={available && options.results.includes(result)} onCheckedChange={() => toggleResult(result)} />
                    <label htmlFor={id}>{RESULT_LABEL[result]}</label>
                  </span>
                );
              })}
            </div>
          </div>
        </fieldset>

        <div className="flex flex-col gap-1 ml-auto text-[10px] text-[var(--c-tx4)] text-right">
          {blocked
            ? <span className="text-amber-600 dark:text-amber-400">{blocked}</span>
            : (
              <span className="flex items-center gap-1 justify-end">
                <Repeat size={11} />
                {pass === null ? 'As fast as the outputs take them' : <>≈ <b className="text-[var(--c-tx1)]">{formatDuration(pass)}</b> a pass</>}
              </span>
            )}
          <span>originally {formatDuration(recording.durationMs)}</span>
        </div>
      </div>
      {status && state !== 'idle' && <Progress status={status} />}
    </div>
  );
}
