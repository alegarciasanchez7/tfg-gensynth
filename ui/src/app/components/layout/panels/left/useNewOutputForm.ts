import { useMemo, useState } from 'react';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { SharedOutput } from '../../../../types';
import type { CreateOutputOptions } from '../../../../context/crudTypes';
import { defaultConnectorConfig, validateConnectorConfig } from '../../../../core/connectorFields';
import { nameTaken } from '../../../../core/sharedOutputs';

/** The connector a new output starts with: File Output when installed, else the first one. */
function defaultConnector(connectors: readonly ConnectorPluginDescriptor[]): ConnectorPluginDescriptor | null {
  return connectors.find((descriptor) => descriptor.pluginId === 'file') ?? connectors[0] ?? null;
}

/** What the fields of a new output hold, and whether an output can be created with them. */
export interface NewOutputForm {
  name: string;
  setName: (name: string) => void;
  connector: ConnectorPluginDescriptor | null;
  changeConnector: (pluginId: string) => void;
  config: Record<string, unknown>;
  setConfig: (config: Record<string, unknown>) => void;
  /** The name the output gets: the typed one, else the fallback. */
  finalName: string;
  /** Another output already has the final name (case ignored). */
  taken: boolean;
  /** A name, a free one, a connector and valid settings. */
  valid: boolean;
  /** What CREATE_OUTPUT is sent with. */
  options: () => CreateOutputOptions;
  /** Back to an empty name and the default connector. */
  reset: () => void;
}

/**
 * State of the fields of a new output. `fallbackName` is the name used while none is typed (the
 * Add flow dialog names the output after the flow).
 */
export function useNewOutputForm(
  connectors: readonly ConnectorPluginDescriptor[],
  outputs: readonly SharedOutput[],
  fallbackName = '',
): NewOutputForm {
  const [name, setName] = useState('');
  const [pluginId, setPluginId] = useState(() => defaultConnector(connectors)?.pluginId ?? '');
  const [config, setConfig] = useState<Record<string, unknown>>(() => {
    const first = defaultConnector(connectors);
    return first ? defaultConnectorConfig(first.fields) : {};
  });
  // The connectors may arrive after the form was opened: start with the default one then
  const connector = connectors.find((descriptor) => descriptor.pluginId === pluginId) ?? defaultConnector(connectors);
  const errors = useMemo(() => (connector ? validateConnectorConfig(connector.fields, config) : {}), [connector, config]);
  const finalName = name.trim() || fallbackName.trim();
  const taken = nameTaken(outputs, finalName);

  const changeConnector = (next: string) => {
    const descriptor = connectors.find((entry) => entry.pluginId === next);
    setPluginId(next);
    setConfig(descriptor ? defaultConnectorConfig(descriptor.fields) : {});
  };

  return {
    name,
    setName,
    connector,
    changeConnector,
    config,
    setConfig,
    finalName,
    taken,
    valid: Boolean(finalName) && !taken && connector !== null && Object.keys(errors).length === 0,
    options: () => ({ name: finalName, technology: connector?.pluginId ?? '', connectorConfig: config }),
    reset: () => {
      const first = defaultConnector(connectors);
      setName('');
      setPluginId(first?.pluginId ?? '');
      setConfig(first ? defaultConnectorConfig(first.fields) : {});
    },
  };
}
