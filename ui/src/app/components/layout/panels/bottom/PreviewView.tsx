import { useState } from 'react';
import { ChevronRight } from 'lucide-react';
import { useApp } from '../../../../context';
import { LiveMonitor } from '../../../workspace/outputs/LiveMonitor';

interface PreviewViewProps {
  running: boolean;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

/**
 * Live tab of the bottom panel: the template of a flow and the last messages GenSynth sent for it
 * (time, result and message), with pause and clear. It links to the monitor of the flow's output,
 * which also shows what the other flows of the output send.
 */
export function PreviewView({ running }: Readonly<PreviewViewProps>) {
  const { state, actions } = useApp();
  const { groups } = state;
  const [selectedFlowId, setSelectedFlowId] = useState<string | null>(
    state.selection.type === 'flow' ? state.selection.flowId ?? null : null,
  );

  const allFlows = groups.flatMap(g => g.flows.map(f => ({ ...f, groupName: g.name })));

  // Select the first flow once there is one (adjusting state while rendering)
  if (!selectedFlowId && allFlows.length > 0) {
    setSelectedFlowId(allFlows[0].id);
  }

  const currentFlow = allFlows.find(f => f.id === selectedFlowId);
  const output = currentFlow?.outputId ? state.outputs?.find(o => o.id === currentFlow.outputId) : undefined;

  return (
    <div className="flex-1 flex flex-col overflow-hidden">
      <div className="flex items-center gap-2 px-3 py-1.5 border-b border-[var(--c-br2)] shrink-0 overflow-x-auto">
        <span className="text-[10px] text-[var(--c-tx4)] whitespace-nowrap" style={MONO}>
          Flow:
        </span>
        <div className="flex gap-1">
          {allFlows.map(f => (
            <button
              key={f.id}
              onClick={() => setSelectedFlowId(f.id)}
              className={`px-2 py-0.5 rounded text-[10px] transition-all whitespace-nowrap ${
                selectedFlowId === f.id
                  ? 'bg-cyan-500/15 border border-cyan-500/30 text-cyan-500'
                  : 'text-[var(--c-tx4)] hover:text-[var(--c-tx2)]'
              }`}
              style={MONO}
            >
              {f.name}
            </button>
          ))}
        </div>
        <div className="flex-1" />
        {output && (
          <>
            <span className="text-[10px] text-cyan-600 dark:text-cyan-400 whitespace-nowrap" style={MONO}>
              → {output.name}
            </span>
            <button
              type="button"
              onClick={() => actions.selectOutput(output.id)}
              className="flex items-center gap-0.5 text-[10px] text-cyan-700 dark:text-cyan-400 hover:underline whitespace-nowrap"
              style={MONO}
            >
              Whole output <ChevronRight size={10} />
            </button>
          </>
        )}
      </div>

      <div className="flex-1 flex overflow-hidden">
        {/* Left: Template */}
        <div className="flex-1 border-r border-[var(--c-br2)] flex flex-col overflow-hidden">
          <div className="px-3 py-1.5 bg-[var(--c-bg1)] border-b border-[var(--c-br2)]">
            <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase" style={MONO}>
              Template
            </span>
          </div>
          <div className="flex-1 overflow-auto p-3 bg-[var(--c-bg3)]">
            <pre className="text-[11px] text-violet-600 dark:text-violet-400 leading-relaxed" style={MONO}>
              {currentFlow?.template || '// no template defined'}
            </pre>
          </div>
        </div>

        {/* Right: last messages of the flow */}
        <div className="flex-1 flex flex-col overflow-hidden">
          <div className="px-3 py-1.5 bg-[var(--c-bg1)] border-b border-[var(--c-br2)]">
            <span className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase" style={MONO}>
              Last messages of this flow
            </span>
          </div>
          {currentFlow ? (
            <LiveMonitor
              key={currentFlow.id}
              target={{ flowId: currentFlow.id }}
              rate={running ? state.flowMetrics?.[currentFlow.id]?.throughput ?? 0 : undefined}
              variant="list"
            />
          ) : (
            <div className="flex items-center justify-center h-full text-center text-[var(--c-tx5)] text-[11px]" style={MONO}>
              No flows yet.
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
