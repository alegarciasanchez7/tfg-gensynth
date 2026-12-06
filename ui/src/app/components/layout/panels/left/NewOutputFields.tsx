import { Input } from '../../../ui/input';
import { ConnectorConfigForm } from '../../../common/ConnectorConfigForm';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { NewOutputForm } from './useNewOutputForm';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

interface NewOutputFieldsProps {
  form: NewOutputForm;
  connectors: readonly ConnectorPluginDescriptor[];
  /** Placeholder of the name (the fallback name, when there is one). */
  namePlaceholder?: string;
  autoFocus?: boolean;
}

/** Name, connector and connector settings of a new output. */
export function NewOutputFields({ form, connectors, namePlaceholder = 'readings', autoFocus = false }: Readonly<NewOutputFieldsProps>) {
  return (
    <div className="space-y-4">
      <div className="space-y-2">
        <label className="text-xs text-[var(--c-tx3)]" htmlFor="output-name">Output name</label>
        <Input
          id="output-name"
          value={form.name}
          onChange={(event) => form.setName(event.target.value)}
          placeholder={namePlaceholder}
          className="bg-[var(--c-bg1)] border-[var(--c-br1)] text-[var(--c-tx1)] placeholder-[var(--c-tx4)]"
          autoFocus={autoFocus}
        />
        {form.taken && (
          <span role="alert" className="text-[10px] text-red-500" style={MONO}>
            Another output is named "{form.finalName}": give this one another name
          </span>
        )}
      </div>

      <div className="space-y-2">
        <label className="text-xs text-[var(--c-tx3)]" htmlFor="output-connector">Connector</label>
        <select
          id="output-connector"
          value={form.connector?.pluginId ?? ''}
          onChange={(event) => form.changeConnector(event.target.value)}
          className="w-full bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded px-2.5 py-1.5 text-[11px] text-[var(--c-tx1)] outline-none focus:border-cyan-500/50"
          style={MONO}
          disabled={connectors.length === 0}
        >
          {connectors.length === 0 && <option value="">No connectors installed</option>}
          {connectors.map((descriptor) => (
            <option key={descriptor.pluginId} value={descriptor.pluginId}>
              {descriptor.displayName} ({descriptor.pluginId}@{descriptor.pluginVersion})
            </option>
          ))}
        </select>
      </div>

      {form.connector ? (
        <ConnectorConfigForm key={form.connector.pluginId} connector={form.connector} config={form.config} onChange={form.setConfig} />
      ) : (
        <p className="text-[10px] text-[var(--c-tx4)]" style={MONO}>No connectors loaded yet.</p>
      )}
    </div>
  );
}
