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
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { SharedOutput } from '../../../../types';
import type { CreateOutputOptions } from '../../../../context/crudTypes';
import { commandErrorMessage } from '../../../../core/errorMessage';
import { NewOutputFields } from './NewOutputFields';
import { useNewOutputForm } from './useNewOutputForm';

interface CreateOutputDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** The latest version of every installed connector. */
  connectors: readonly ConnectorPluginDescriptor[];
  /** The outputs of the project, to refuse a name already used. */
  outputs: readonly SharedOutput[];
  onCreate: (options: CreateOutputOptions) => Promise<SharedOutput>;
  /** Called with the new output once the Core accepted it. */
  onCreated?: (output: SharedOutput) => void;
}

/**
 * Dialog that creates an output: a connector set up once. Flows of any group can send to it;
 * when several do, they share it.
 */
export function CreateOutputDialog({ open, onOpenChange, connectors, outputs, onCreate, onCreated }: Readonly<CreateOutputDialogProps>) {
  const form = useNewOutputForm(connectors, outputs);
  const [submitting, setSubmitting] = useState(false);

  const changeOpen = (next: boolean) => {
    if (!next) form.reset();
    onOpenChange(next);
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!form.valid) return;
    setSubmitting(true);
    try {
      const output = await onCreate(form.options());
      toast.success(`Output "${output.name}" created`);
      changeOpen(false);
      onCreated?.(output);
    } catch (error) {
      toast.error(commandErrorMessage(error, 'Unable to create the output'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={changeOpen}>
      <DialogContent className="bg-[var(--c-bg2)] border-[var(--c-br1)] text-[var(--c-tx2)] max-h-[90vh] overflow-y-auto">
        <form onSubmit={submit} className="space-y-4">
          <DialogHeader>
            <DialogTitle className="text-[var(--c-tx1)]">New output</DialogTitle>
            <DialogDescription className="text-[var(--c-tx4)]">
              Where flows send their messages. Several flows, from any group, can send to the same output.
            </DialogDescription>
          </DialogHeader>

          <NewOutputFields form={form} connectors={connectors} autoFocus />

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => changeOpen(false)}
              className="border-[var(--c-br1)] hover:bg-[var(--c-bg5)] text-[var(--c-tx2)]"
            >
              Cancel
            </Button>
            <Button type="submit" disabled={!form.valid || submitting} className="bg-cyan-600 hover:bg-cyan-700 text-white">
              Create output
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
