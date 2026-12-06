import { useState } from 'react';
import { AlertTriangle, FolderOpen, KeyRound } from 'lucide-react';
import { Checkbox } from '../../ui/checkbox';
import { Input } from '../../ui/input';
import type { RecordingResult, RecordingStatus } from '../../../types';
import {
  RECORDING_RESULTS,
  fileNameOf,
  formatFileSize,
  isAbsolutePath,
  withRecordingExtension,
} from '../../../core/recordingFiles';
import { formatCount } from '../../../core/metricsFormat';

interface RecordPopoverProps {
  recording: RecordingStatus;
  /** Whether the simulation runs: REC can only change while it is stopped. */
  running: boolean;
  /** The path proposed when REC is off: a dated name in the recordings folder. */
  proposedPath: string;
  /** Desktop app: a save dialog to choose the file. */
  onBrowse?: (currentPath: string) => Promise<string | null>;
  /** Arms REC (or changes the armed settings); resolves whether the Core accepted it. */
  onArm: (settings: { path: string; results: RecordingResult[] }) => Promise<boolean>;
  /** Turns REC off. */
  onDisarm: () => Promise<boolean>;
  /** Closes the popover. */
  onClose: () => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

const RESULT_LABELS: Record<RecordingResult, { label: string; hint: string }> = {
  sent: { label: 'Sent', hint: 'messages the output accepted' },
  failed: { label: 'Failed', hint: 'messages the output refused, with their error' },
  dropped: { label: 'Dropped', hint: 'messages lost on purpose by the event loss of a flow' },
};

const SECONDARY_BUTTON =
  'flex items-center gap-1 px-2 py-1 rounded border border-[var(--c-br1)] text-[11px] text-[var(--c-tx3)] ' +
  'hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-50 disabled:cursor-not-allowed';

/**
 * What REC records: the .gsrec file and the results to keep. While the simulation runs it only
 * shows the recording in progress, as a recording covers a whole run.
 */
export function RecordPopover({
  recording, running, proposedPath, onBrowse, onArm, onDisarm, onClose,
}: Readonly<RecordPopoverProps>) {
  const armed = recording.state !== 'off';
  const [path, setPath] = useState(armed && recording.path ? recording.path : proposedPath);
  const [results, setResults] = useState<RecordingResult[]>(
    recording.results.length > 0 ? recording.results : ['sent', 'failed'],
  );
  const [busy, setBusy] = useState(false);

  if (running) {
    return (
      <div className="flex flex-col gap-2 text-[11px] text-[var(--c-tx2)]" style={MONO}>
        <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase">Recording</span>
        {recording.state === 'recording' && recording.path ? (
          <>
            <span className="truncate text-[var(--c-tx1)]" title={recording.path}>{fileNameOf(recording.path)}</span>
            <span className="text-[var(--c-tx4)]">
              {formatCount(recording.messages)} msgs · {formatFileSize(recording.bytes)} · {recording.results.join(', ')}
            </span>
            <span className="text-[var(--c-tx4)]">STOP saves the file. PAUSE keeps it open.</span>
          </>
        ) : (
          <span className="text-[var(--c-tx4)]">This run is not recorded. Turn REC on before START.</span>
        )}
        {recording.error && <span className="text-red-500">{recording.error}</span>}
      </div>
    );
  }

  const finalPath = withRecordingExtension(path);
  const pathError = finalPath === ''
    ? 'Choose the file of the recording'
    : (isAbsolutePath(finalPath) ? null : 'Write the full path of the file');
  const canArm = !busy && pathError === null && results.length > 0;

  const toggleResult = (result: RecordingResult, checked: boolean) => {
    setResults((current) => RECORDING_RESULTS.filter((r) => (r === result ? checked : current.includes(r))));
  };

  const browse = async () => {
    if (!onBrowse) return;
    const chosen = await onBrowse(finalPath);
    if (chosen) setPath(chosen);
  };

  const run = async (action: () => Promise<boolean>) => {
    setBusy(true);
    try {
      if (await action()) onClose();
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex flex-col gap-3 text-[11px] text-[var(--c-tx2)]" style={MONO}>
      <div className="flex flex-col gap-1">
        <label htmlFor="recording-path" className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase">
          Recording file
        </label>
        <div className="flex items-center gap-1">
          <Input
            id="recording-path"
            value={path}
            onChange={(event) => setPath(event.target.value)}
            spellCheck={false}
            className="h-7 text-[11px]"
            aria-invalid={pathError !== null}
          />
          {onBrowse && (
            <button type="button" onClick={browse} className={SECONDARY_BUTTON} title="Choose the file">
              <FolderOpen size={11} /> Browse…
            </button>
          )}
        </div>
        {pathError && <span className="text-[10px] text-amber-500">{pathError}</span>}
        {!pathError && finalPath !== path.trim() && (
          <span className="text-[10px] text-[var(--c-tx4)]">Saved as {fileNameOf(finalPath)}</span>
        )}
      </div>

      <fieldset className="flex flex-col gap-1.5">
        <legend className="mb-1 text-[9px] text-[var(--c-tx5)] tracking-widest uppercase">Messages to record</legend>
        {RECORDING_RESULTS.map((result) => (
          <label key={result} className="flex items-center gap-2 cursor-pointer">
            <Checkbox
              checked={results.includes(result)}
              onCheckedChange={(checked) => toggleResult(result, checked === true)}
              aria-label={RESULT_LABELS[result].label}
            />
            <span className="text-[var(--c-tx1)]">{RESULT_LABELS[result].label}</span>
            <span className="text-[10px] text-[var(--c-tx4)]">{RESULT_LABELS[result].hint}</span>
          </label>
        ))}
        {results.length === 0 && <span className="text-[10px] text-amber-500">Choose at least one</span>}
      </fieldset>

      <div className="flex flex-col gap-1 text-[10px] text-[var(--c-tx4)]">
        <span className="flex items-start gap-1.5">
          <KeyRound size={11} className="mt-px shrink-0" />
          Passwords of the outputs are not saved: the replay asks for them.
        </span>
        <span className="flex items-start gap-1.5">
          <AlertTriangle size={11} className="mt-px shrink-0" />
          Each message takes about 100-150 bytes: long fast runs make big files.
        </span>
        {recording.error && <span className="text-red-500">Last recording: {recording.error}</span>}
      </div>

      <div className="flex items-center justify-end gap-1.5">
        {armed && (
          <button type="button" disabled={busy} onClick={() => run(onDisarm)} className={SECONDARY_BUTTON}>
            Turn off
          </button>
        )}
        <button
          type="button"
          disabled={!canArm}
          onClick={() => run(() => onArm({ path: finalPath, results }))}
          className="flex items-center gap-1.5 px-2.5 py-1 rounded border border-red-500/50 bg-red-500/10 text-[11px] text-red-500 hover:bg-red-500/20 transition-all disabled:opacity-50 disabled:cursor-not-allowed"
        >
          {armed ? 'Update' : 'Record next run'}
        </button>
      </div>
    </div>
  );
}
