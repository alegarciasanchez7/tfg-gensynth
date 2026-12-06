import { ArrowLeft, FolderOpen } from 'lucide-react';
import type { RecordingOpened } from '../../types';
import { RECORDING_FILE_EXTENSION } from '../../core/recordingFiles';

interface ReplayHeaderProps {
  recording: RecordingOpened;
  /** Opens another recording. */
  onOpen: () => void;
  /** Closes the recording and goes back to the editor. */
  onBack: () => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

const BUTTON_CLASS =
  'flex items-center gap-1.5 px-2.5 py-1 rounded border border-[var(--c-br1)] text-[11px] text-[var(--c-tx3)] ' +
  'hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)] transition-all shrink-0';

/** Name of the file without its extension, which is shown dimmed after it. */
function baseName(fileName: string): string {
  return fileName.toLowerCase().endsWith(RECORDING_FILE_EXTENSION)
    ? fileName.slice(0, -RECORDING_FILE_EXTENSION.length)
    : fileName;
}

/**
 * Top bar of the replay mode: the REPLAY badge, the open recording and the way back to the editor.
 */
export function ReplayHeader({ recording, onOpen, onBack }: Readonly<ReplayHeaderProps>) {
  const project = recording.header.project;
  return (
    <header
      className="flex items-center gap-3 px-3 py-2 border-b border-[var(--c-br2)] bg-[var(--c-bg2)] shrink-0 min-w-0"
      style={MONO}
    >
      <span className="text-[13px] font-bold text-[var(--c-tx1)] shrink-0">GenSynth</span>
      <span className="px-2 py-0.5 rounded bg-violet-500/15 border border-violet-500/40 text-[10px] font-bold tracking-widest text-violet-600 dark:text-violet-300 shrink-0">
        REPLAY
      </span>
      <span className="min-w-0 truncate text-[12px] text-[var(--c-tx1)] select-text" title={recording.path}>
        {baseName(recording.fileName)}
        <span className="text-[var(--c-tx5)]">{RECORDING_FILE_EXTENSION}</span>
      </span>
      {project && (
        <span className="hidden md:inline min-w-0 truncate text-[10px] text-[var(--c-tx4)]">
          recorded from {project}
        </span>
      )}
      <div className="flex-1" />
      <button type="button" onClick={onOpen} className={BUTTON_CLASS} title="Open another recording">
        <FolderOpen size={12} /> Open…
      </button>
      <button type="button" onClick={onBack} className={BUTTON_CLASS} title="Close the recording and go back to the project">
        <ArrowLeft size={12} /> Back to editor
      </button>
    </header>
  );
}
