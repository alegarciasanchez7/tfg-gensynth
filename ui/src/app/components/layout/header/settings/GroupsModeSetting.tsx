import { useState } from 'react';
import { ArrowDownWideNarrow, Layers, Loader2 } from 'lucide-react';
import { useApp } from '../../../../context';
import type { OutputMode } from '../../../../types';
import { RadioGroup, RadioGroupItem } from '../../../ui/radio-group';

const GROUPS_MODE_OPTIONS: { mode: OutputMode; title: string; description: string; icon: typeof Layers }[] = [
  {
    mode: 'parallel',
    title: 'Parallel',
    description: 'Every group sends on its own, without waiting for the others.',
    icon: Layers,
  },
  {
    mode: 'sequential',
    title: 'Sequential',
    description: 'On each tick the groups send one after another, in the order of the group list.',
    icon: ArrowDownWideNarrow,
  },
];

/**
 * Simulation setting: how the groups run relative to each other on each tick. Saved with the
 * project and applied live, from the next tick.
 */
export function GroupsModeSetting() {
  const { state, actions } = useApp();
  const { groupsMode } = state.settings;
  const [pending, setPending] = useState(false);

  const apply = async (next: OutputMode) => {
    if (next === groupsMode) return;
    setPending(true);
    try {
      await actions.updateGroupsMode(next);
    } catch {
      // Already reported and rolled back by the action
    } finally {
      setPending(false);
    }
  };

  return (
    <div className="flex flex-col gap-2">
      <span className="flex items-center gap-2 text-[9px] text-[var(--c-tx5)] tracking-widest uppercase">
        Groups run
        {pending && <Loader2 size={11} className="animate-spin text-cyan-400" aria-label="Applying" />}
      </span>
      <RadioGroup
        aria-label="Groups run"
        value={groupsMode}
        onValueChange={(mode) => apply(mode as OutputMode)}
        className="grid grid-cols-1 sm:grid-cols-2 gap-2"
      >
        {GROUPS_MODE_OPTIONS.map(({ mode, title, description, icon: Icon }) => {
          const selected = groupsMode === mode;
          return (
            <label
              key={mode}
              htmlFor={`groups-mode-${mode}`}
              className={`flex items-start gap-2.5 rounded-lg border px-3 py-2.5 cursor-pointer transition-colors ${
                selected
                  ? 'border-cyan-500/60 bg-cyan-500/10'
                  : 'border-[var(--c-br2)] bg-[var(--c-bg1)] hover:bg-cyan-500/5'
              }`}
            >
              <RadioGroupItem
                id={`groups-mode-${mode}`}
                value={mode}
                aria-label={title}
                className="mt-0.5 border-[var(--c-br3)] data-[state=checked]:border-cyan-500"
              />
              <span className="flex flex-col gap-0.5">
                <span className={`flex items-center gap-1.5 text-[11px] font-medium ${selected ? 'text-cyan-400' : 'text-[var(--c-tx1)]'}`}>
                  <Icon size={12} />
                  {title}
                </span>
                <span className="text-[10px] text-[var(--c-tx4)]">{description}</span>
              </span>
            </label>
          );
        })}
      </RadioGroup>
      <span className="text-[10px] text-[var(--c-tx4)]">
        Inside each group, its Output Mode still decides the order of its flows. Change the order of the
        groups with Move up / Move down in the group menu (⋮).
      </span>
    </div>
  );
}
