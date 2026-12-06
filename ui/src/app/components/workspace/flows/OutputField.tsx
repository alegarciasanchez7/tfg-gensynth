import { useState } from 'react';
import { AlertTriangle, ChevronRight } from 'lucide-react';
import { useApp } from '../../../context';
import type { Flow } from '../../../types';
import { FieldRow } from '../../common/FieldRow';
import { CreateOutputDialog } from '../../layout/panels/left/CreateOutputDialog';
import { connectorName, flowFormatLabel, mixedOutputFormats } from '../../../core/sharedOutputs';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
/** Value of the output select that opens the New output dialog. */
const NEW_OUTPUT = '__new__';

interface OutputFieldProps {
  flow: Flow;
  /** Points the flow to another output. */
  onChange: (outputId: string) => void;
}

/**
 * OUTPUT block of a flow: the output it sends to (every flow has one), a link to the output and a
 * warning when the formats of its flows differ.
 */
export function OutputField({ flow, onChange }: Readonly<OutputFieldProps>) {
  const { state, actions } = useApp();
  const output = state.outputs.find((candidate) => candidate.id === flow.outputId) ?? null;
  const [isCreateOpen, setIsCreateOpen] = useState(false);

  const chooseOutput = (value: string) => {
    if (value === NEW_OUTPUT) {
      setIsCreateOpen(true);
    } else if (value && value !== flow.outputId) {
      onChange(value);
    }
  };

  // Only one file needs one format: a queue takes messages of any format
  const mixed = output?.technology === 'file' ? mixedOutputFormats(state.groups, output.id, state.formatTemplates) : null;

  return (
    <div className="flex flex-col gap-2">
      <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase" style={MONO}>Output</span>
      <FieldRow label="Sends to">
        <select
          aria-label="Output"
          value={output?.id ?? ''}
          onChange={(event) => chooseOutput(event.target.value)}
          className="bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded px-2.5 py-1.5 text-[11px] text-[var(--c-tx1)] outline-none focus:border-cyan-500/50 transition-all w-full"
          style={MONO}
        >
          {!output && <option value="">{flow.outputId ? 'Output not found' : 'Choose an output'}</option>}
          {state.outputs.map((candidate) => (
            <option key={candidate.id} value={candidate.id}>
              {candidate.name} · {connectorName(state.connectorCatalog, candidate.technology)}
            </option>
          ))}
          <option value={NEW_OUTPUT}>+ New output…</option>
        </select>
      </FieldRow>
      {output && (
        <button
          type="button"
          onClick={() => actions.selectOutput(output.id)}
          style={MONO}
          className="self-start flex items-center gap-0.5 text-[10px] text-cyan-700 dark:text-cyan-400 hover:underline"
        >
          Edit output <ChevronRight size={10} />
        </button>
      )}
      {!output && (
        <div role="alert" className="rounded border border-red-500/40 bg-red-500/10 px-2.5 py-2 text-[10px] text-red-600 dark:text-red-400" style={MONO}>
          {flow.outputId ? 'Its output no longer exists: choose another one.' : 'Choose the output this flow sends to.'}
        </div>
      )}
      {mixed && output && (
        <div role="alert" className="flex gap-1.5 rounded border border-amber-500/40 bg-amber-500/10 px-2.5 py-2 text-[10px] text-amber-700 dark:text-amber-300" style={MONO}>
          <AlertTriangle size={11} className="shrink-0 mt-px" />
          <span>
            This flow's Message Format is {flowFormatLabel(flow, state.formatTemplates[flow.id])}; the flows of "{output.name}" use{' '}
            {[...mixed].map(([name, format]) => `${name}: ${format}`).join(', ')}. START will refuse it until they match.
          </span>
        </div>
      )}

      {isCreateOpen && (
        <CreateOutputDialog
          open={isCreateOpen}
          onOpenChange={setIsCreateOpen}
          connectors={state.latestConnectors}
          outputs={state.outputs}
          onCreate={actions.createOutput}
          onCreated={(created) => onChange(created.id)}
        />
      )}
    </div>
  );
}
