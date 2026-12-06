import { Disc, FolderOpen, Play, X } from 'lucide-react';
import type { RecordingSaved } from '../../../../types';
import { fileNameOf, formatDuration, formatFileSize } from '../../../../core/recordingFiles';
import { formatCount } from '../../../../core/metricsFormat';

interface RecordingSavedBarProps {
  /** The recording just saved (STOP). */
  recording: RecordingSaved;
  /** Shows the folder of the file in the file explorer. */
  onShowInFolder?: (path: string) => void;
  /** Opens the recording in the replay mode. */
  onOpenInReplay?: (path: string) => void;
  /** Hides the bar. */
  onDismiss?: () => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

const BUTTON_CLASS =
  'flex items-center gap-1 px-1.5 py-0.5 rounded border border-[var(--c-br1)] text-[10px] text-[var(--c-tx3)] ' +
  'hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all shrink-0';

/**
 * Line above the logs after a recorded run: the file, its totals and what can be done with it.
 * It stays until dismissed or replaced by the next recording.
 */
export function RecordingSavedBar({ recording, onShowInFolder, onOpenInReplay, onDismiss }: Readonly<RecordingSavedBarProps>) {
  const totals = [
    `${formatCount(recording.messages)} msgs`,
    recording.failed > 0 ? `${formatCount(recording.failed)} failed` : null,
    recording.dropped > 0 ? `${formatCount(recording.dropped)} dropped` : null,
    formatDuration(recording.durationMs),
    formatFileSize(recording.bytes),
  ].filter(Boolean).join(' · ');

  return (
    <div
      className="flex items-center gap-2 px-3 py-1 border-b border-[var(--c-br2)] bg-red-500/5 shrink-0 min-w-0"
      style={MONO}
      role="status"
      aria-label="Recording saved"
    >
      <Disc size={11} className="text-red-500 shrink-0" />
      <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase shrink-0">Recording saved</span>
      <span className="min-w-0 truncate text-[10px] text-[var(--c-tx1)] select-text" title={recording.path}>
        {fileNameOf(recording.path)}
      </span>
      <span className="flex-1 min-w-0 truncate text-[10px] text-[var(--c-tx4)]">{totals}</span>
      {onOpenInReplay && (
        <button
          type="button"
          onClick={() => onOpenInReplay(recording.path)}
          className={BUTTON_CLASS}
          title="Open the recording in the replay mode"
          aria-label="Open recording in replay"
        >
          <Play size={10} /> Open in replay
        </button>
      )}
      {onShowInFolder && (
        <button
          type="button"
          onClick={() => onShowInFolder(recording.path)}
          className={BUTTON_CLASS}
          title="Show the file in the file explorer"
          aria-label="Show recording in folder"
        >
          <FolderOpen size={10} /> Show in folder
        </button>
      )}
      {onDismiss && (
        <button
          type="button"
          onClick={onDismiss}
          className="p-0.5 rounded text-[var(--c-tx4)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)] shrink-0"
          title="Hide"
          aria-label="Hide recording saved"
        >
          <X size={11} />
        </button>
      )}
    </div>
  );
}
