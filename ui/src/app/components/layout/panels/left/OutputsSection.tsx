import { useState } from 'react';
import { ChevronDown, MoreVertical, Pencil, Plus, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import { useApp } from '../../../../context';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '../../../ui/dropdown-menu';
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from '../../../ui/alert-dialog';
import { ConfirmDeleteDialog } from '../../../common/ConfirmDeleteDialog';
import { CreateOutputDialog } from './CreateOutputDialog';
import type { SharedOutput } from '../../../../types';
import { commandErrorMessage } from '../../../../core/errorMessage';
import { connectorTag, flowsOfOutput, flowsWithOwnConnector, type FlowOfGroup } from '../../../../core/sharedOutputs';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

/** Small badge with the connector of an output. */
function ConnectorTag({ pluginId, selected }: Readonly<{ pluginId: string; selected: boolean }>) {
  return (
    <span
      className={`px-1 py-0.5 rounded text-[8px] font-bold border shrink-0 ${
        selected ? 'border-cyan-500/40 text-cyan-600 dark:text-cyan-400 bg-cyan-500/10' : 'border-[var(--c-br1)] text-[var(--c-tx3)] bg-[var(--c-bg1)]'
      }`}
      style={MONO}
    >
      {connectorTag(pluginId)}
    </span>
  );
}

/**
 * OUTPUTS section of the left panel: every output of the project. The shared outputs first (a
 * click opens their workspace), then, folded, the own connector of each flow (a click opens the
 * flow).
 */
export function OutputsSection() {
  const { state, actions } = useApp();
  const { outputs, groups, selection } = state;
  const [isCreateOpen, setIsCreateOpen] = useState(false);
  const [ownOpen, setOwnOpen] = useState(false);
  const [toDelete, setToDelete] = useState<SharedOutput | null>(null);
  const [inUse, setInUse] = useState<{ output: SharedOutput; users: FlowOfGroup[] } | null>(null);
  const own = flowsWithOwnConnector(groups, outputs);

  const askDelete = (output: SharedOutput) => {
    const users = flowsOfOutput(groups, output.id);
    if (users.length > 0) {
      setInUse({ output, users });
    } else {
      setToDelete(output);
    }
  };

  const confirmDelete = async () => {
    if (!toDelete) return;
    const output = toDelete;
    setToDelete(null);
    try {
      await actions.deleteOutput(output.id);
      if (selection.type === 'output' && selection.outputId === output.id) actions.clearSelection();
      toast.success(`Output "${output.name}" deleted`);
    } catch (error) {
      toast.error(commandErrorMessage(error, 'Unable to delete the output'));
    }
  };

  return (
    <section className="border-t border-[var(--c-br1)] shrink-0 max-h-[40%] flex flex-col" aria-label="Outputs">
      <div className="px-3 py-2 flex items-center justify-between">
        <h2 className="text-[11px] font-bold uppercase tracking-[0.2em] text-[var(--c-tx3)]" style={MONO}>Outputs</h2>
        <button
          type="button"
          onClick={() => setIsCreateOpen(true)}
          title="New shared output"
          aria-label="New shared output"
          className="p-1 rounded text-[var(--c-tx4)] hover:text-cyan-500 hover:bg-[var(--c-bg5)] transition-all"
        >
          <Plus size={13} />
        </button>
      </div>

      <div className="overflow-y-auto pb-2">
        <div className="px-3 pb-1 text-[9px] text-[var(--c-tx5)] tracking-widest uppercase" style={MONO}>
          Shared ({outputs.length})
        </div>
        {outputs.map((output) => {
          const selected = selection.type === 'output' && selection.outputId === output.id;
          const users = flowsOfOutput(groups, output.id);
          const live = users.some(({ group }) => group.status === 'running');
          const dirty = state.dirtyItems.outputIds.has(output.id);
          return (
            <div
              key={output.id}
              role="button"
              tabIndex={0}
              onClick={() => actions.selectOutput(output.id)}
              onKeyDown={(event) => {
                if (event.target !== event.currentTarget || (event.key !== 'Enter' && event.key !== ' ')) return;
                event.preventDefault();
                actions.selectOutput(output.id);
              }}
              className={`flex items-center gap-1.5 px-3 py-1.5 border-l-2 cursor-pointer transition-all ${
                selected ? 'bg-cyan-500/10 border-l-cyan-500' : 'border-l-transparent hover:bg-cyan-500/5'
              }`}
            >
              <ConnectorTag pluginId={output.technology} selected={selected} />
              <span className={`text-[11px] truncate ${selected ? 'text-[var(--c-tx1)]' : 'text-[var(--c-tx3)]'}`} style={MONO}>
                {output.name}
              </span>
              {dirty && <span className="text-amber-400 font-bold text-xs" title="Unsaved changes">*</span>}
              <span className="ml-auto text-[9px] text-[var(--c-tx4)] whitespace-nowrap flex items-center gap-1" style={MONO}>
                {live && <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse" />}
                {users.length} {users.length === 1 ? 'flow' : 'flows'}
              </span>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <button
                    type="button"
                    aria-label={`Actions of output ${output.name}`}
                    onClick={(event) => event.stopPropagation()}
                    className="p-0.5 rounded text-[var(--c-tx4)] hover:text-[var(--c-tx2)] hover:bg-black/10 transition-colors"
                  >
                    <MoreVertical size={13} />
                  </button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end" className="w-36 bg-[var(--c-bg2)] border-[var(--c-br1)]">
                  <DropdownMenuItem
                    onClick={(event) => { event.stopPropagation(); actions.selectOutput(output.id); }}
                    className="text-xs text-[var(--c-tx2)] focus:bg-cyan-500/10 focus:text-cyan-500"
                  >
                    <Pencil size={12} className="mr-2" /> Edit output
                  </DropdownMenuItem>
                  <DropdownMenuItem
                    onClick={(event) => { event.stopPropagation(); askDelete(output); }}
                    className="text-xs text-red-500 focus:bg-red-500/10 focus:text-red-400"
                  >
                    <Trash2 size={12} className="mr-2" /> Delete output
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </div>
          );
        })}
        <button
          type="button"
          onClick={() => setIsCreateOpen(true)}
          className="mx-3 my-1 w-[calc(100%-1.5rem)] rounded border border-dashed border-[var(--c-br1)] py-1 text-[10px] text-[var(--c-tx4)] hover:text-cyan-500 hover:border-cyan-500/40 transition-colors"
          style={MONO}
        >
          + add output
        </button>

        <button
          type="button"
          onClick={() => setOwnOpen(!ownOpen)}
          aria-expanded={ownOpen}
          className="w-full flex items-center gap-1 px-3 pt-2 pb-1 text-[9px] text-[var(--c-tx5)] tracking-widest uppercase hover:text-[var(--c-tx3)]"
          style={MONO}
        >
          <ChevronDown size={10} className={`transition-transform ${ownOpen ? '' : '-rotate-90'}`} />
          Own connectors ({own.length})
        </button>
        {ownOpen && own.map(({ group, flow }) => {
          const selected = selection.type === 'flow' && selection.flowId === flow.id;
          return (
            <button
              type="button"
              key={flow.id}
              onClick={() => actions.selectFlow(group.id, flow.id)}
              className={`w-full flex items-center gap-1.5 px-3 py-1 text-left border-l-2 transition-all ${
                selected ? 'bg-violet-500/10 border-l-violet-500' : 'border-l-transparent hover:bg-violet-500/5'
              }`}
            >
              <ConnectorTag pluginId={flow.technology} selected={false} />
              <span className="text-[11px] text-[var(--c-tx3)] truncate" style={MONO}>{flow.name}</span>
              <span className="ml-auto text-[9px] text-[var(--c-tx4)] truncate" style={MONO}>{group.name}</span>
            </button>
          );
        })}
      </div>

      {isCreateOpen && (
        <CreateOutputDialog
          open={isCreateOpen}
          onOpenChange={setIsCreateOpen}
          connectors={state.latestConnectors}
          outputs={outputs}
          onCreate={actions.createOutput}
          onCreated={(output) => actions.selectOutput(output.id)}
        />
      )}

      <ConfirmDeleteDialog
        open={toDelete !== null}
        onOpenChange={(open) => { if (!open) setToDelete(null); }}
        title={`Delete output "${toDelete?.name ?? ''}"?`}
        description="No flow uses it. This cannot be undone once the project is saved."
        confirmLabel="Delete"
        onConfirm={confirmDelete}
      />

      <AlertDialog open={inUse !== null} onOpenChange={(open) => { if (!open) setInUse(null); }}>
        <AlertDialogContent className="bg-[var(--c-bg2)] border-[var(--c-br1)] text-[var(--c-tx2)]">
          <AlertDialogHeader>
            <AlertDialogTitle className="text-[var(--c-tx1)]" style={MONO}>
              Cannot delete "{inUse?.output.name}"
            </AlertDialogTitle>
            <AlertDialogDescription className="text-[var(--c-tx4)]">
              It is used by {inUse?.users.length} {inUse?.users.length === 1 ? 'flow' : 'flows'}. Point them to another
              output or to their own connector first:
            </AlertDialogDescription>
          </AlertDialogHeader>
          <ul className="text-[11px] text-[var(--c-tx2)] flex flex-col gap-0.5 pl-2" style={MONO}>
            {inUse?.users.map(({ group, flow }) => <li key={flow.id}>{group.name} / {flow.name}</li>)}
          </ul>
          <AlertDialogFooter>
            <AlertDialogAction className="bg-cyan-600 hover:bg-cyan-700 text-white">OK</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </section>
  );
}
