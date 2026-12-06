import { useState, type FormEvent } from 'react';
import { KeyRound, Plug } from 'lucide-react';
import type { RecordedOutput } from '../../types';
import type { ConnectorPluginDescriptor } from '../../core/types';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '../ui/dialog';
import { ConnectorConfigForm } from '../common/ConnectorConfigForm';
import type { ConnectorConfigValues } from '../../core/connectorFields';

interface ReplayOutputDialogProps {
  /** The output being edited; the dialog is closed when null. */
  output: RecordedOutput | null;
  /** The connector of the output, or null when it is not installed. */
  connector: ConnectorPluginDescriptor | null;
  /** Settings the replay uses now: the recorded ones with the changes on top. */
  config: ConnectorConfigValues;
  onSave: (config: ConnectorConfigValues) => void;
  onCancel: () => void;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

/** The form of one output: mounted for each output opened, so it starts from its settings. */
function OutputForm({ output, connector, config, onSave, onCancel }: Readonly<Omit<ReplayOutputDialogProps, 'output'> & { output: RecordedOutput }>) {
  const [draft, setDraft] = useState<ConnectorConfigValues>(config);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    onSave(draft);
  };

  return (
    <form onSubmit={submit} className="flex flex-col gap-4">
      <DialogHeader className="flex flex-col gap-2">
        <div className="flex items-center gap-2">
          <Plug size={14} className="text-cyan-600 dark:text-cyan-400" />
          <DialogTitle className="text-sm font-semibold text-[var(--c-tx1)]">Output {output.name}</DialogTitle>
        </div>
        <DialogDescription className="text-xs text-[var(--c-tx3)] leading-relaxed">
          Where the replay sends the messages of this output. The changes are kept until the recording is closed,
          and are never written in the recording.
        </DialogDescription>
      </DialogHeader>
      {output.secretFields.length > 0 && (
        <p className="flex gap-1.5 rounded border border-amber-500/40 bg-amber-500/10 px-2 py-1.5 text-[10px] text-amber-700 dark:text-amber-300">
          <KeyRound size={12} className="shrink-0 mt-px" />
          The password was not saved in the recording: type it to replay.
        </p>
      )}
      {connector ? (
        <div className="max-h-[55vh] overflow-y-auto pr-1">
          <ConnectorConfigForm connector={connector} config={draft} onChange={setDraft} showAllErrors />
        </div>
      ) : (
        <p className="rounded border border-dashed border-[var(--c-br2)] px-3 py-3 text-[10px] text-[var(--c-tx4)]">
          No connector "{output.technology}" is installed: the replay cannot send to this output. Import its plugin
          from Connectors → Import plugin.
        </p>
      )}
      <DialogFooter className="flex items-center justify-end gap-2">
        <button
          type="button"
          onClick={onCancel}
          className="px-3 py-1.5 rounded border border-[var(--c-br1)] text-xs text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)]"
        >
          Cancel
        </button>
        <button
          type="submit"
          disabled={!connector}
          className="px-3 py-1.5 rounded border border-cyan-600/60 bg-cyan-500/15 text-xs font-semibold text-cyan-700 dark:text-cyan-300 hover:bg-cyan-500/25 disabled:opacity-50 disabled:cursor-not-allowed"
        >
          Save
        </button>
      </DialogFooter>
    </form>
  );
}

/**
 * Edits the copy of a recorded output the replay sends to: its settings and the password that
 * was not saved in the recording.
 */
export function ReplayOutputDialog(props: Readonly<ReplayOutputDialogProps>) {
  const { output, onCancel } = props;
  return (
    <Dialog open={output !== null} onOpenChange={(open) => { if (!open) onCancel(); }}>
      <DialogContent className="sm:max-w-lg bg-[var(--c-bg2)] border-[var(--c-br1)] text-[var(--c-tx2)]" style={MONO}>
        {output && <OutputForm key={output.id} {...props} output={output} />}
      </DialogContent>
    </Dialog>
  );
}
