import { useState, type FormEvent } from 'react';
import { toast } from 'sonner';
import { Button } from '../../../ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '../../../ui/dialog';
import { Input } from '../../../ui/input';
import type { Group, Flow, SharedOutput } from '../../../../types';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import { NamingPatternFields } from '../../../common/NamingPatternFields';
import { buildPatternNames } from '../../../../core/namingPattern';
import { findFlowNameConflict } from '../../../../core/flowNames';
import { commandErrorMessage } from '../../../../core/errorMessage';
import type { CreateFlowHandler, CreateOutputOptions } from '../../../../context/crudTypes';
import { NewOutputFields } from './NewOutputFields';
import { useNewOutputForm } from './useNewOutputForm';

const DEFAULT_REPEAT_COUNT = '2';
const DEFAULT_REPEAT_PATTERN = '${name} ${index}';

function isPositiveInteger(value: string): boolean {
  const parsed = Number(value);
  return value.trim() !== '' && Number.isInteger(parsed) && parsed >= 1;
}

/** Subtitle of the dialog: Repeater, add to a given group, or pick the group. */
function dialogDescription(repeat: boolean | undefined, groupId: string | undefined, targetGroup: Group | undefined): string {
  if (repeat) return 'Create several flows with the same initial configuration.';
  if (!groupId) return 'Create a new flow. Select a group first.';
  const where = targetGroup ? `"${targetGroup.name}"` : 'this group';
  return `Create a new flow inside ${where}.`;
}

/** Value of the Output select that creates a new output with the flow. */
const NEW_OUTPUT = '__new__';

/** Line under the Output select: what the chosen output means for the new flows. */
function outputHint(chosenOutput: SharedOutput | null, repeat: boolean): string {
  if (chosenOutput) return `It sends with the connector and settings of "${chosenOutput.name}".`;
  return repeat ? 'A new output, created with the flows; all of them send to it.' : 'A new output, created with the flow.';
}

/**
 * Keeps the form in sync with its props while rendering (instead of in effects): follows a new
 * groupId and resets the form when the dialog closes.
 */
function useFormSync(open: boolean, groupId: string | undefined, onGroupChange: (groupId: string) => void, onClose: () => void): void {
  const [synced, setSynced] = useState({ open, groupId });
  if (synced.open === open && synced.groupId === groupId) return;

  setSynced({ open, groupId });
  if (groupId && synced.groupId !== groupId) {
    onGroupChange(groupId);
  }
  if (!open) {
    onClose();
  }
}

interface CreateFlowDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Groups of the project: used to check duplicate flow names and, without `groupId`, to pick the group. */
  groups?: Group[];
  /** If provided, binds directly to this group and hides the group selector. */
  groupId?: string;
  latestConnectors: ConnectorPluginDescriptor[];
  onCreateFlow: CreateFlowHandler;
  onSelectFlow?: (groupId: string, flowId: string) => void;
  /** Repeater mode: creates N flows with the same initial configuration and a naming pattern. */
  repeat?: boolean;
  /** Outputs the new flow may send to. */
  outputs?: readonly SharedOutput[];
  /** Creates the new output chosen with "+ New output" before the flows. */
  onCreateOutput?: (options: CreateOutputOptions) => Promise<SharedOutput>;
}

export function CreateFlowDialog({
  open,
  onOpenChange,
  groups,
  groupId,
  latestConnectors,
  onCreateFlow,
  onSelectFlow,
  repeat = false,
  outputs = [],
  onCreateOutput,
}: Readonly<CreateFlowDialogProps>) {
  const [selectedGroupId, setSelectedGroupId] = useState(groupId || '');
  const [flowName, setFlowName] = useState('');
  const [flowEveryTicks, setFlowEveryTicks] = useState('1');
  const [repeatCount, setRepeatCount] = useState(DEFAULT_REPEAT_COUNT);
  const [repeatPattern, setRepeatPattern] = useState(DEFAULT_REPEAT_PATTERN);
  const [isSubmitting, setIsSubmitting] = useState(false);
  // The output of the new flows: one of the project, or a new one (the default when there is none)
  const [outputChoice, setOutputChoice] = useState('');
  const chosenOutput = outputs.find((output) => output.id === outputChoice)
    ?? (outputChoice === NEW_OUTPUT ? null : outputs[0] ?? null);
  // The new output is named after the flow unless another name is typed
  const newOutput = useNewOutputForm(latestConnectors, outputs, flowName);

  useFormSync(open, groupId, setSelectedGroupId, () => {
    setFlowName('');
    setFlowEveryTicks('1');
    setRepeatCount(DEFAULT_REPEAT_COUNT);
    setRepeatPattern(DEFAULT_REPEAT_PATTERN);
    setIsSubmitting(false);
    setOutputChoice('');
    newOutput.reset();
    if (!groupId) {
      setSelectedGroupId('');
    }
  });

  const everyTicksValid = isPositiveInteger(flowEveryTicks);
  const repeatValid = !repeat || (isPositiveInteger(repeatCount) && repeatPattern.trim() !== '');
  const outputValid = chosenOutput !== null || (newOutput.valid && onCreateOutput !== undefined);

  // Flow names must be unique inside the group (the Core rejects duplicates too). The Repeater
  // instead asks the Core to rename taken names with a " (2)" suffix, shown in its preview
  const targetGroup = groups?.find((g) => g.id === (groupId || selectedGroupId));
  const existingFlows = targetGroup?.flows ?? [];
  const existingNames = existingFlows.map((f) => f.name);
  const nameError = repeat ? null : findFlowNameConflict(existingFlows, flowName);

  /** The chosen output, or the new one created now (null if it could not be created). */
  const outputOfNewFlows = async (): Promise<SharedOutput | null> => {
    if (chosenOutput) return chosenOutput;
    if (!onCreateOutput) return null;
    try {
      const output = await onCreateOutput(newOutput.options());
      // If the flow then fails, trying again uses this output instead of creating another one
      setOutputChoice(output.id);
      return output;
    } catch (error) {
      toast.error(commandErrorMessage(error, 'Unable to create the output'));
      return null;
    }
  };

  const handleCreateFlow = async (event?: FormEvent<HTMLFormElement>) => {
    event?.preventDefault();
    if (isSubmitting || !everyTicksValid || !repeatValid || !outputValid || nameError) return;
    const targetGroupId = groupId || selectedGroupId;
    if (!targetGroupId) {
      toast.error('Please select a group first');
      return;
    }

    const everyTicks = Number(flowEveryTicks);
    const names = repeat
      ? buildPatternNames(repeatPattern, flowName.trim(), Number(repeatCount))
      : [flowName.trim()];

    setIsSubmitting(true);
    // A new output is created first: every flow made here sends to it
    const output = await outputOfNewFlows();
    if (!output) {
      setIsSubmitting(false);
      return;
    }
    const created: Flow[] = [];
    try {
      // One after another so the flows keep the order of their names
      for (const name of names) {
        created.push(await onCreateFlow(targetGroupId, { // NOSONAR: one after another on purpose, to keep the order
          name,
          technology: output.technology,
          // Legacy host/port/topic: the destination is part of the output's settings.
          // Legacy interval/burst are left out: generation is paced by the global tick clock.
          host: '',
          port: 0,
          template: '{}',
          outputId: output.id,
          everyTicks,
          autoRename: repeat, // the Repeater never fails on a taken name
        }));
      }
      // With autoRename the Core answers with the final name of each flow
      const renamed = created.filter((flow, i) => flow.name !== names[i].trim()).length;
      const renamedNote = renamed > 0 ? ` (${renamed} renamed to keep the names unique)` : '';
      toast.success(repeat ? `${created.length} flows created${renamedNote}` : `Flow "${created[0].name}" created`);
    } catch (error) {
      const message = commandErrorMessage(error, 'Unable to create flow');
      toast.error(repeat ? `Created ${created.length} of ${names.length} flows: ${message}` : message);
      if (created.length === 0) {
        setIsSubmitting(false);
        return;
      }
    }

    if (onSelectFlow) {
      onSelectFlow(targetGroupId, created[0].id);
    }
    onOpenChange(false);
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg max-h-[75vh] flex flex-col bg-[var(--c-bg2)] border-[var(--c-br1)] text-[var(--c-tx2)]">
        <form onSubmit={handleCreateFlow} className="flex-1 flex flex-col min-h-0">
          <DialogHeader className="shrink-0 mb-4">
            <DialogTitle className="text-[var(--c-tx1)]">{repeat ? 'Repeater' : 'Add flow'}</DialogTitle>
            <DialogDescription className="text-[var(--c-tx4)]">
              {dialogDescription(repeat, groupId, targetGroup)}
            </DialogDescription>
          </DialogHeader>

          <div className="flex-1 overflow-y-auto pr-1 min-h-0 space-y-4">
            {groups && !groupId && (
              <div className="space-y-2">
                <label className="text-xs text-[var(--c-tx3)]" htmlFor="flow-group-select">
                  Group
                </label>
                <select
                  id="flow-group-select"
                  value={selectedGroupId}
                  onChange={(event) => setSelectedGroupId(event.target.value)}
                  className="flex h-9 w-full rounded-md border border-[var(--c-br1)] bg-[var(--c-bg1)] px-3 py-2 text-sm text-[var(--c-tx1)] shadow-sm transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-500"
                  required
                >
                  <option value="">Select a group...</option>
                  {groups.map((g) => (
                    <option key={g.id} value={g.id}>
                      {g.name}
                    </option>
                  ))}
                </select>
              </div>
            )}

            <div className="grid gap-3 sm:grid-cols-2">
              <div className="space-y-2 sm:col-span-2">
                <label className="text-xs text-[var(--c-tx3)]" htmlFor="flow-name">
                  {repeat ? 'Base name' : 'Name'}
                </label>
                <Input
                  id="flow-name"
                  value={flowName}
                  onChange={(event) => setFlowName(event.target.value)}
                  placeholder="Sensor 1"
                  aria-invalid={nameError !== null}
                  aria-describedby={nameError ? 'flow-name-error' : undefined}
                  className="bg-[var(--c-bg1)] border-[var(--c-br1)] text-[var(--c-tx1)] placeholder-[var(--c-tx4)]"
                  autoFocus
                  required
                />
                {nameError && (
                  <p id="flow-name-error" role="alert" className="text-[10px] text-red-500">
                    {nameError}
                  </p>
                )}
              </div>

              <div className="space-y-2 sm:col-span-2">
                <label className="text-xs text-[var(--c-tx3)]" htmlFor="flow-every-ticks">
                  Every N ticks
                </label>
                <Input
                  id="flow-every-ticks"
                  type="number"
                  min={1}
                  step={1}
                  value={flowEveryTicks}
                  onChange={(event) => setFlowEveryTicks(event.target.value)}
                  placeholder="1"
                  aria-invalid={!everyTicksValid}
                  className="bg-[var(--c-bg1)] border-[var(--c-br1)] text-[var(--c-tx1)] placeholder-[var(--c-tx4)]"
                />
                <p className="text-[10px] text-[var(--c-tx4)]">1 message every N ticks (whole number ≥ 1)</p>
              </div>

              <div className="space-y-2 sm:col-span-2">
                <label className="text-xs text-[var(--c-tx3)]" htmlFor="flow-output">
                  Output
                </label>
                <select
                  id="flow-output"
                  value={chosenOutput?.id ?? NEW_OUTPUT}
                  onChange={(event) => setOutputChoice(event.target.value)}
                  className="flex h-9 w-full rounded-md border border-[var(--c-br1)] bg-[var(--c-bg1)] px-3 py-2 text-sm text-[var(--c-tx1)] shadow-sm transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-500"
                >
                  {outputs.map((output) => (
                    <option key={output.id} value={output.id}>
                      {output.name} · {latestConnectors.find((c) => c.pluginId === output.technology)?.displayName ?? output.technology}
                    </option>
                  ))}
                  <option value={NEW_OUTPUT}>+ New output</option>
                </select>
                <p className="text-[10px] text-[var(--c-tx4)]">{outputHint(chosenOutput, repeat)}</p>
              </div>

              {!chosenOutput && (
                <div className="sm:col-span-2 rounded border border-[var(--c-br1)] p-3">
                  <NewOutputFields form={newOutput} connectors={latestConnectors} namePlaceholder={flowName.trim() || 'Same as the flow'} />
                </div>
              )}
            </div>

            {repeat && (
              <div className="pt-2 border-t border-[var(--c-br2)]">
                <NamingPatternFields
                  count={repeatCount}
                  onCountChange={setRepeatCount}
                  pattern={repeatPattern}
                  onPatternChange={setRepeatPattern}
                  itemName={flowName.trim() || 'Flow'}
                  countLabel="Number of flows"
                  itemsNoun="flows"
                  existingNames={existingNames}
                  collisionMode="rename"
                  onSubmit={() => void handleCreateFlow()}
                />
              </div>
            )}
          </div>

          <DialogFooter className="shrink-0 pt-4 border-t border-[var(--c-br2)] mt-4">
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              className="border-[var(--c-br1)] hover:bg-[var(--c-bg5)] text-[var(--c-tx2)]"
            >
              Cancel
            </Button>
            <Button
              type="submit"
              disabled={
                isSubmitting
                || (!groupId && !selectedGroupId)
                || !flowName.trim()
                || !everyTicksValid
                || !repeatValid
                || !outputValid
                || nameError !== null
              }
              className="bg-cyan-600 hover:bg-cyan-700 text-white"
            >
              {repeat ? `Create ${repeatCount} flows` : 'Create flow'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
