import { useMemo, useState } from 'react';
import { ChevronRight, Plug, RotateCcw, Share2, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import type { SharedOutput } from '../../types';
import { useApp } from '../../context';
import { FieldRow } from '../common/FieldRow';
import { ConnectorConfigForm } from '../common/ConnectorConfigForm';
import { ConfirmDeleteDialog } from '../common/ConfirmDeleteDialog';
import { defaultConnectorConfig } from '../../core/connectorFields';
import { commandErrorMessage } from '../../core/errorMessage';
import { connectorName, flowFormatLabel, flowsOfOutput, mixedOutputFormats } from '../../core/sharedOutputs';
import { LiveMonitor } from './outputs/LiveMonitor';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const INPUT_CLASS =
  'bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded px-2.5 py-1.5 text-[11px] text-[var(--c-tx1)] outline-none focus:border-cyan-500/50 transition-all w-full';

/** Whether another output already has the name (trimmed, ignoring case), as the Core checks. */
function nameTaken(outputs: readonly SharedOutput[], name: string, outputId: string): boolean {
  const wanted = name.trim().toLowerCase();
  return outputs.some((output) => output.id !== outputId && output.name.trim().toLowerCase() === wanted);
}

/** Why a name cannot be applied to the output, or null when it can. */
function outputNameError(outputs: readonly SharedOutput[], name: string, outputId: string): string | null {
  if (!name.trim()) return 'The name cannot be empty';
  return nameTaken(outputs, name, outputId) ? 'Another output has this name' : null;
}

/** Messages per second of the flows of an output. */
function outputRate(users: ReturnType<typeof flowsOfOutput>, metrics: Record<string, { throughput?: number } | undefined>): number {
  return users.reduce((sum, { flow }) => sum + (metrics[flow.id]?.throughput ?? 0), 0);
}

interface OutputWorkspaceProps {
  output: SharedOutput;
}

/**
 * Workspace of a shared output: its name, connector and settings (Settings), the flows that send
 * to it, and what they send (Live).
 */
export function OutputWorkspace({ output }: Readonly<OutputWorkspaceProps>) {
  const { state, actions } = useApp();
  const [tab, setTab] = useState<'settings' | 'live'>('settings');
  const [draftName, setDraftName] = useState(output.name);
  const [syncedName, setSyncedName] = useState(output.name);
  const [isDeleteOpen, setIsDeleteOpen] = useState(false);
  // Reset the draft when the saved name changes (adjusting state while rendering)
  if (syncedName !== output.name) {
    setSyncedName(output.name);
    setDraftName(output.name);
  }

  const users = useMemo(() => flowsOfOutput(state.groups, output.id), [state.groups, output.id]);
  const mixed = useMemo(
    // Only one file needs one format: a queue takes messages of any format
    () => (output.technology === 'file' ? mixedOutputFormats(state.groups, output.id, state.formatTemplates) : null),
    [state.groups, output.id, output.technology, state.formatTemplates],
  );
  const connectors = useMemo(
    () => [...state.latestConnectors].sort((left, right) => left.displayName.localeCompare(right.displayName)),
    [state.latestConnectors],
  );
  const connector = connectors.find((descriptor) => descriptor.pluginId === output.technology) ?? null;
  const isDirty = state.dirtyItems.outputIds.has(output.id);
  const running = users.some(({ group }) => group.status === 'running');
  const rate = outputRate(users, state.flowMetrics);

  const update = (changes: Partial<Omit<SharedOutput, 'id'>>) => {
    actions.updateOutput(output.id, changes).catch((error: unknown) => {
      toast.error(commandErrorMessage(error, 'Unable to update the output'), { id: `output-error-${output.id}` });
    });
  };

  const nameError = outputNameError(state.outputs, draftName, output.id);

  const handleNameChange = (value: string) => {
    setDraftName(value);
    const name = value.trim();
    if (name && name !== output.name && !nameTaken(state.outputs, name, output.id)) {
      update({ name });
    }
  };

  const handleConnectorChange = (pluginId: string) => {
    const descriptor = connectors.find((entry) => entry.pluginId === pluginId);
    if (!descriptor) return;
    update({ technology: pluginId, connectorConfig: defaultConnectorConfig(descriptor.fields) });
  };

  const handleDelete = async () => {
    try {
      await actions.deleteOutput(output.id);
      actions.clearSelection();
      toast.success(`Output "${output.name}" deleted`);
    } catch (error) {
      toast.error(commandErrorMessage(error, 'Unable to delete the output'));
    } finally {
      setIsDeleteOpen(false);
    }
  };

  const handleDiscard = () => {
    actions.discardItemChanges('output', output.id);
    toast.info(`Changes discarded for output "${output.name}"`);
  };

  return (
    <div className="flex-1 flex flex-col overflow-hidden">
      {/* Header */}
      <div className="px-4 py-3 border-b border-[var(--c-br2)] flex items-center gap-3 shrink-0 bg-[var(--c-bg2)]">
        <Share2 size={12} className="text-cyan-500" />
        <div className="flex flex-col">
          <span className="text-sm text-[var(--c-tx1)] flex items-center gap-1" style={MONO}>
            {output.name}
            {isDirty && <span className="text-amber-400 font-bold text-xs" title="Unsaved changes">*</span>}
          </span>
          <span className="text-[9px] text-[var(--c-tx4)] tracking-widest uppercase" style={MONO}>
            Shared output · {connectorName(state.connectorCatalog, output.technology)}
          </span>
        </div>
        <div className="ml-auto flex items-center gap-1.5">
          <button
            onClick={handleDiscard}
            disabled={!isDirty}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] text-[var(--c-tx4)] text-[10px] tracking-wider hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-30 disabled:cursor-not-allowed"
            style={MONO}
            title="Revert the output to its last saved state (Ctrl+Z)"
          >
            <RotateCcw size={11} /> Discard
          </button>
          <button
            onClick={() => setIsDeleteOpen(true)}
            disabled={users.length > 0}
            title={users.length > 0 ? 'Point its flows to another output or to their own connector first' : 'Delete this output'}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded border border-red-500/40 bg-red-500/10 text-red-500 text-[10px] tracking-wider hover:bg-red-500/20 transition-all disabled:opacity-40 disabled:cursor-not-allowed"
            style={MONO}
          >
            <Trash2 size={11} /> Delete
          </button>
        </div>
      </div>

      {/* Tabs */}
      <div className="flex items-center gap-4 px-4 border-b border-[var(--c-br2)] shrink-0 bg-[var(--c-bg2)]" role="tablist">
        {(['settings', 'live'] as const).map((id) => (
          <button
            key={id}
            role="tab"
            aria-selected={tab === id}
            onClick={() => setTab(id)}
            className={`py-1.5 text-[10px] tracking-widest uppercase border-b-2 transition-all flex items-center gap-1.5 ${
              tab === id ? 'text-cyan-500 border-cyan-500' : 'text-[var(--c-tx4)] border-transparent hover:text-[var(--c-tx2)]'
            }`}
            style={MONO}
          >
            {id === 'settings' ? 'Settings' : 'Live'}
            {id === 'live' && running && <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse" />}
          </button>
        ))}
      </div>

      {users.length > 0 && tab === 'settings' && (
        <div className="px-4 py-1.5 text-[10px] text-[var(--c-tx4)] bg-[var(--c-bg1)] border-b border-[var(--c-br2)] shrink-0" style={MONO}>
          Delete is off while flows use it: in use by {users.length} {users.length === 1 ? 'flow' : 'flows'}.
        </div>
      )}

      {tab === 'live' ? (
        <LiveMonitor
          key={output.id}
          target={{ outputId: output.id }}
          flows={users.map(({ flow }) => ({ id: flow.id, name: flow.name }))}
          rate={running ? rate : undefined}
        />
      ) : (
        <div className="flex-1 overflow-y-auto">
          <div className="p-4 grid gap-6 md:grid-cols-2">
            {/* Configuration */}
            <section className="flex flex-col gap-3" aria-label="Output configuration">
              <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase" style={MONO}>Configuration</span>
              <FieldRow label="Name">
                <input
                  aria-label="Output name"
                  value={draftName}
                  onChange={(event) => handleNameChange(event.target.value)}
                  onBlur={() => setDraftName(output.name)}
                  aria-invalid={nameError !== null}
                  className={INPUT_CLASS}
                  style={MONO}
                />
                {nameError && (
                  <span role="alert" className="text-[9px] text-red-500" style={MONO}>{nameError} · not applied</span>
                )}
              </FieldRow>
              <FieldRow label="Connector">
                <select
                  aria-label="Output connector"
                  value={output.technology}
                  onChange={(event) => handleConnectorChange(event.target.value)}
                  className={INPUT_CLASS}
                  style={MONO}
                >
                  {!connector && <option value={output.technology}>{output.technology} (not installed)</option>}
                  {connectors.map((descriptor) => (
                    <option key={descriptor.pluginId} value={descriptor.pluginId}>
                      {descriptor.displayName} {descriptor.pluginVersion}
                    </option>
                  ))}
                </select>
              </FieldRow>
              {connector ? (
                <ConnectorConfigForm
                  key={`${output.id}:${connector.pluginId}`}
                  connector={connector}
                  config={output.connectorConfig}
                  onChange={(connectorConfig) => update({ connectorConfig })}
                  showAllErrors
                />
              ) : (
                <div className="rounded border border-dashed border-[var(--c-br2)] px-3 py-3 text-[10px] text-[var(--c-tx4)]" style={MONO}>
                  No connector "{output.technology}" is installed. Import its plugin from Connectors → Import plugin.
                </div>
              )}
              <p className="text-[10px] text-[var(--c-tx4)] leading-relaxed" style={MONO}>
                {output.technology === 'file'
                  ? 'One file for all its flows, named after the output plus the date it is created, straight in the output directory (no group folder). Its format is the Message Format of its flows. '
                  : 'One connection for all its flows. '}
                Connection changes apply on the next START.
              </p>
            </section>

            {/* Flows */}
            <section className="flex flex-col gap-2" aria-label="Flows using this output">
              <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase flex items-center gap-1.5" style={MONO}>
                <Plug size={10} /> Flows using this output ({users.length})
              </span>
              {users.length === 0 ? (
                <div className="rounded border border-dashed border-[var(--c-br2)] px-3 py-3 text-[10px] text-[var(--c-tx4)]" style={MONO}>
                  No flow sends here yet. In a flow, choose Sends to → Shared output → {output.name}.
                </div>
              ) : (
                <ul className="flex flex-col rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] divide-y divide-[var(--c-br2)]">
                  {users.map(({ group, flow }) => (
                    <li key={flow.id}>
                      <button
                        type="button"
                        onClick={() => actions.selectFlow(group.id, flow.id)}
                        className="w-full flex items-center gap-2 px-3 py-2 text-left text-[11px] hover:bg-cyan-500/5 transition-colors"
                        style={MONO}
                      >
                        <span className="text-[var(--c-tx4)]">{group.name} /</span>
                        <span className={`text-[var(--c-tx1)] ${flow.enabled ? '' : 'opacity-50'}`}>{flow.name}</span>
                        <span className="ml-auto text-[9px] text-[var(--c-tx4)]">
                          {flowFormatLabel(flow, state.formatTemplates[flow.id])}
                        </span>
                        <ChevronRight size={11} className="text-[var(--c-tx5)]" />
                      </button>
                    </li>
                  ))}
                </ul>
              )}
              {mixed && (
                <div role="alert" className="rounded border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-[10px] text-amber-700 dark:text-amber-300" style={MONO}>
                  Its flows use different Message Formats ({[...mixed].map(([name, format]) => `${name}: ${format}`).join(', ')}).
                  {output.technology === 'file' ? ' START will refuse them until they match.' : ''}
                </div>
              )}
            </section>
          </div>
        </div>
      )}

      <ConfirmDeleteDialog
        open={isDeleteOpen}
        onOpenChange={setIsDeleteOpen}
        title={`Delete output "${output.name}"?`}
        description="No flow uses it. This cannot be undone once the project is saved."
        confirmLabel="Delete"
        onConfirm={handleDelete}
      />
    </div>
  );
}
