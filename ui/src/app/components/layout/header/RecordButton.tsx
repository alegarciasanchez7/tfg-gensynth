import { useState } from 'react';
import { Circle } from 'lucide-react';
import { Popover, PopoverContent, PopoverTrigger } from '../../ui/popover';
import { useApp } from '../../../context';
import { RecordPopover } from './RecordPopover';
import { defaultRecordingPath, formatFileSize, recordingProjectName } from '../../../core/recordingFiles';
import { formatCount } from '../../../core/metricsFormat';
import { isSimulationActive } from '../../../core/systemStatus';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

/**
 * REC, next to START: arms the recording of the next run in a .gsrec file. While a run is
 * recorded it becomes a pill with the messages and size written so far.
 */
export function RecordButton() {
  const { state, actions } = useApp();
  const [open, setOpen] = useState(false);
  const { recording } = state;
  // A paused run is still recorded: REC changes apply from the next START
  const running = isSimulationActive(state.systemStatus);
  const isDesktop = state.connectionMode === 'jcef';

  const proposedPath = recording.defaultFolder
    ? defaultRecordingPath(recording.defaultFolder, recordingProjectName(state.currentFileName), new Date())
    : '';

  let toneClass = 'border-[var(--c-br1)] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:border-[var(--c-br3)] hover:bg-[var(--c-bg5)]';
  let title = 'Record the next run to replay it';
  if (recording.state === 'recording') {
    toneClass = 'border-red-500/60 bg-red-500/15 text-red-500';
    title = `Recording to ${recording.path ?? ''}`;
  } else if (recording.state === 'armed') {
    toneClass = 'border-red-500/50 bg-red-500/5 text-red-500 hover:bg-red-500/15';
    title = `The next START records to ${recording.path ?? ''}`;
  }

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <button
          type="button"
          title={title}
          aria-label="REC"
          data-state-rec={recording.state}
          className={`flex items-center gap-1.5 px-2.5 py-1.5 rounded border text-xs transition-all ${toneClass}`}
          style={MONO}
        >
          <Circle
            size={9}
            fill={recording.state === 'off' ? 'none' : 'currentColor'}
            className={recording.state === 'recording' ? 'animate-pulse' : ''}
          />
          REC
          {recording.state === 'recording' && (
            <span className="text-[10px] text-red-400" data-testid="rec-progress">
              {formatCount(recording.messages)} msgs · {formatFileSize(recording.bytes)}
            </span>
          )}
        </button>
      </PopoverTrigger>
      <PopoverContent align="start" className="w-[380px] bg-[var(--c-bg2)] border-[var(--c-br1)]">
        {open && (
          <RecordPopover
            recording={recording}
            running={running}
            proposedPath={proposedPath}
            onBrowse={isDesktop ? actions.pickRecordingFile : undefined}
            onArm={actions.updateRecording}
            onDisarm={() => actions.updateRecording(null)}
            onClose={() => setOpen(false)}
          />
        )}
      </PopoverContent>
    </Popover>
  );
}
