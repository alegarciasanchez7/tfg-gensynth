import { useState, type FormEvent } from 'react';
import { FolderOpen } from 'lucide-react';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '../ui/dialog';
import { Input } from '../ui/input';
import { isAbsolutePath, withRecordingExtension } from '../../core/recordingFiles';

interface OpenRecordingDialogProps {
  isOpen: boolean;
  onCancel: () => void;
  /** Opens the recording; resolves whether it opened (the dialog then closes). */
  onOpen: (filePath: string) => Promise<boolean>;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

/**
 * Browser mode: the path of the recording to open, typed by the user. The browser cannot give the
 * path of a picked file, and the Core reads the file on this computer.
 */
export function OpenRecordingDialog({ isOpen, onCancel, onOpen }: Readonly<OpenRecordingDialogProps>) {
  const [path, setPath] = useState('');
  const [busy, setBusy] = useState(false);
  const file = withRecordingExtension(path);
  const valid = isAbsolutePath(file);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    if (!valid || busy) return;
    setBusy(true);
    try {
      if (await onOpen(file)) {
        setPath('');
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <Dialog open={isOpen} onOpenChange={(open) => { if (!open && !busy) onCancel(); }}>
      <DialogContent className="sm:max-w-lg bg-[var(--c-bg2)] border-[var(--c-br1)] text-[var(--c-tx2)]" style={MONO}>
        <form onSubmit={(event) => { void submit(event); }} className="flex flex-col gap-3">
          <DialogHeader className="flex flex-col gap-2">
            <div className="flex items-center gap-2 text-violet-500">
              <FolderOpen size={18} />
              <DialogTitle className="text-sm font-semibold text-[var(--c-tx1)]">Open a recording</DialogTitle>
            </div>
            <DialogDescription className="text-xs text-[var(--c-tx3)] leading-relaxed">
              Full path of the .gsrec file on this computer. The project stays loaded: go back to it from the replay.
            </DialogDescription>
          </DialogHeader>
          <label htmlFor="open-recording-path" className="sr-only">Recording file</label>
          <Input
            id="open-recording-path"
            autoFocus
            placeholder="/home/me/GenSynth/outputs/recordings/plant.gsrec"
            value={path}
            onChange={(event) => setPath(event.target.value)}
            className="text-[11px]"
          />
          {path.trim() !== '' && !valid && (
            <p className="text-[10px] text-amber-600 dark:text-amber-400">Write the full path, starting at the root of the disk.</p>
          )}
          <DialogFooter className="flex items-center justify-end gap-2">
            <button
              type="button"
              onClick={onCancel}
              disabled={busy}
              className="px-3 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)] disabled:opacity-50"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!valid || busy}
              className="px-3 py-1.5 rounded border border-violet-500/50 bg-violet-500/15 text-xs font-semibold text-violet-700 dark:text-violet-300 hover:bg-violet-500/25 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              {busy ? 'Opening…' : 'Open'}
            </button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
