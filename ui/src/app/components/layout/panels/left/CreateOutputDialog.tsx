import { useMemo, useState, type FormEvent } from 'react';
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
import { ConnectorConfigForm } from '../../../common/ConnectorConfigForm';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { SharedOutput } from '../../../../types';
import type { CreateOutputOptions } from '../../../../context/crudTypes';
import { defaultConnectorConfig, validateConnectorConfig } from '../../../../core/connectorFields';
import { commandErrorMessage } from '../../../../core/errorMessage';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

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

/** The connector a new output starts with: File Output when installed, else the first one. */
function defaultConnector(connectors: readonly ConnectorPluginDescriptor[]): ConnectorPluginDescriptor | null {
  return connectors.find((descriptor) => descriptor.pluginId === 'file') ?? connectors[0] ?? null;
}

/**
 * Dialog that creates a shared output: a connector set up once that several flows, of any group,
 * can send to.
 */
export function CreateOutputDialog({ open, onOpenChange, connectors, outputs, onCreate, onCreated }: Readonly<CreateOutputDialogProps>) {
  const [name, setName] = useState('');
  const [pluginId, setPluginId] = useState(() => defaultConnector(connectors)?.pluginId ?? '');
  const [config, setConfig] = useState<Record<string, unknown>>(() => {
    const connector = defaultConnector(connectors);
    return connector ? defaultConnectorConfig(connector.fields) : {};
  });
  const [submitting, setSubmitting] = useState(false);
  const connector = connectors.find((descriptor) => descriptor.pluginId === pluginId) ?? null;
  const errors = useMemo(() => (connector ? validateConnectorConfig(connector.fields, config) : {}), [connector, config]);
  const taken = outputs.some((output) => output.name.trim().toLowerCase() === name.trim().toLowerCase());

  const reset = () => {
    const first = defaultConnector(connectors);
    setName('');
    setPluginId(first?.pluginId ?? '');
    setConfig(first ? defaultConnectorConfig(first.fields) : {});
  };

  const changeOpen = (next: boolean) => {
    if (!next) reset();
    onOpenChange(next);
  };

  const changeConnector = (next: string) => {
    const descriptor = connectors.find((entry) => entry.pluginId === next);
    setPluginId(next);
    setConfig(descriptor ? defaultConnectorConfig(descriptor.fields) : {});
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!connector) return;
    setSubmitting(true);
    try {
      const output = await onCreate({ name: name.trim(), technology: connector.pluginId, connectorConfig: config });
      toast.success(`Output "${output.name}" created`);
      changeOpen(false);
      onCreated?.(output);
    } catch (error) {
      toast.error(commandErrorMessage(error, 'Unable to create the output'));
    } finally {
      setSubmitting(false);
    }
  };

  const canCreate = Boolean(name.trim()) && !taken && connector !== null && Object.keys(errors).length === 0 && !submitting;

  return (
    <Dialog open={open} onOpenChange={changeOpen}>
      <DialogContent className="bg-[var(--c-bg2)] border-[var(--c-br1)] text-[var(--c-tx2)] max-h-[90vh] overflow-y-auto">
        <form onSubmit={submit} className="space-y-4">
          <DialogHeader>
            <DialogTitle className="text-[var(--c-tx1)]">New shared output</DialogTitle>
            <DialogDescription className="text-[var(--c-tx4)]">
              A connector set up once that several flows can send to, from any group.
            </DialogDescription>
          </DialogHeader>

          <div className="space-y-2">
            <label className="text-xs text-[var(--c-tx3)]" htmlFor="output-name">Name</label>
            <Input
              id="output-name"
              value={name}
              onChange={(event) => setName(event.target.value)}
              placeholder="readings"
              className="bg-[var(--c-bg1)] border-[var(--c-br1)] text-[var(--c-tx1)] placeholder-[var(--c-tx4)]"
              autoFocus
              required
            />
            {taken && (
              <span role="alert" className="text-[10px] text-red-500" style={MONO}>Another output has this name</span>
            )}
          </div>

          <div className="space-y-2">
            <label className="text-xs text-[var(--c-tx3)]" htmlFor="output-connector">Connector</label>
            <select
              id="output-connector"
              value={pluginId}
              onChange={(event) => changeConnector(event.target.value)}
              className="w-full bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded px-2.5 py-1.5 text-[11px] text-[var(--c-tx1)] outline-none focus:border-cyan-500/50"
              style={MONO}
            >
              {connectors.map((descriptor) => (
                <option key={descriptor.pluginId} value={descriptor.pluginId}>
                  {descriptor.displayName} ({descriptor.pluginId}@{descriptor.pluginVersion})
                </option>
              ))}
            </select>
          </div>

          {connector ? (
            <ConnectorConfigForm key={connector.pluginId} connector={connector} config={config} onChange={setConfig} />
          ) : (
            <p className="text-[10px] text-[var(--c-tx4)]" style={MONO}>No connectors loaded yet.</p>
          )}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => changeOpen(false)}
              className="border-[var(--c-br1)] hover:bg-[var(--c-bg5)] text-[var(--c-tx2)]"
            >
              Cancel
            </Button>
            <Button type="submit" disabled={!canCreate} className="bg-cyan-600 hover:bg-cyan-700 text-white">
              Create output
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
