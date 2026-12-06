import { Settings2 } from 'lucide-react';
import type { Flow } from '../../../types';
import { FieldRow } from '../../common/FieldRow';
import { EventLossSection, type EventLossPatch } from './EventLossSection';
import { OutputField } from './OutputField';

interface TechnicalConfigPanelProps {
  flow: Flow;
  activeTab: 'technical' | 'format';
  draftName: string;
  setDraftName: (val: string) => void;
  /** Why the draft name is not applied (empty or used by another flow of the group), if it is not. */
  nameError?: string | null;
  /** Called when the name input loses focus (restores an invalid draft). */
  onNameBlur?: () => void;
  /** Raw text of the "Every N ticks" input (may be temporarily invalid while typing). */
  draftEveryTicks: string;
  setDraftEveryTicks: (val: string) => void;
  onEveryTicksBlur: () => void;
  /** Called with the changed event loss field (applied live by the Core). */
  onEventLossChange: (patch: EventLossPatch) => void;
  /** Points the flow to another output. */
  onOutputChange?: (outputId: string) => void;
}

export function TechnicalConfigPanel({
  flow,
  activeTab,
  draftName,
  setDraftName,
  nameError = null,
  onNameBlur,
  draftEveryTicks,
  setDraftEveryTicks,
  onEveryTicksBlur,
  onEventLossChange,
  onOutputChange = () => undefined,
}: Readonly<TechnicalConfigPanelProps>) {
  return (
    <div
      className={`flex flex-col border-r border-[var(--c-br1)] overflow-y-auto ${
        activeTab === 'format' ? 'hidden md:flex' : 'flex'
      }`}
      style={{ width: '46%', minWidth: 280 }}
    >
      <div className="px-4 py-3 border-b border-[var(--c-br2)] shrink-0">
        <span
          className="text-[10px] text-[var(--c-tx4)] tracking-widest uppercase flex items-center gap-1.5"
          style={{ fontFamily: 'JetBrains Mono, monospace' }}
        >
          <Settings2 size={10} /> Technical Configuration · {flow.technology}
        </span>
      </div>

      <div className="p-4 flex flex-col gap-3">
        {/* Flow details */}
        <div className="flex flex-col gap-2">
          <span
            className="text-[9px] text-[var(--c-tx5)] tracking-widest uppercase"
            style={{ fontFamily: 'JetBrains Mono, monospace' }}
          >
            FLOW INFORMATION
          </span>
          <FieldRow label="Flow Name">
            <input
              aria-label="Flow name"
              value={draftName}
              onChange={(event) => setDraftName(event.target.value)}
              onBlur={onNameBlur}
              placeholder="Flow name"
              aria-invalid={nameError !== null}
              aria-describedby={nameError ? 'flow-name-warning' : undefined}
              className={`bg-[var(--c-bg1)] border rounded px-2.5 py-1.5 text-[11px] text-[var(--c-tx1)] outline-none transition-all w-full ${
                nameError ? 'border-red-500/60 focus:border-red-500/60' : 'border-[var(--c-br1)] focus:border-cyan-500/50'
              }`}
              style={{ fontFamily: 'JetBrains Mono, monospace' }}
            />
            {nameError && (
              <span id="flow-name-warning" role="alert" className="text-[9px] text-red-500" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
                {nameError} · not applied
              </span>
            )}
          </FieldRow>
          <FieldRow label="Every N ticks" description="1 message every N ticks · tick rate in Settings → Simulation">
            <input
              type="number"
              min={1}
              step={1}
              aria-label="Every N ticks"
              value={draftEveryTicks}
              onChange={(event) => setDraftEveryTicks(event.target.value)}
              onBlur={onEveryTicksBlur}
              className="bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded px-2.5 py-1.5 text-[11px] text-[var(--c-tx1)] outline-none focus:border-cyan-500/50 transition-all w-full"
              style={{ fontFamily: 'JetBrains Mono, monospace' }}
            />
          </FieldRow>
        </div>

        <div className="h-px bg-[var(--c-br2)]" />

        {/* The output the flow sends to */}
        <OutputField flow={flow} onChange={onOutputChange} />

        <div className="h-px bg-[var(--c-br2)]" />

        {/* Event loss */}
        <EventLossSection
          lossPercent={flow.lossPercent ?? 0}
          outageEveryTicks={flow.outageEveryTicks ?? 0}
          outageDurationTicks={flow.outageDurationTicks ?? 0}
          onChange={onEventLossChange}
        />
      </div>
    </div>
  );
}
