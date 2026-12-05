import type { Flow, Group, SharedOutput } from '../types';
import type { ConnectorPluginDescriptor } from './types';
import { resolveTemplateFormat } from '../components/workspace/flows/templateFormat';

/** A flow and its group. */
export interface FlowOfGroup {
  group: Group;
  flow: Flow;
}

/** The flows that send to a shared output, in the order of the groups and their flows. */
export function flowsOfOutput(groups: readonly Group[], outputId: string): FlowOfGroup[] {
  return groups.flatMap((group) =>
    group.flows.filter((flow) => flow.outputId === outputId).map((flow) => ({ group, flow })));
}

/** The flows that use their own connector (no shared output, or one that does not exist). */
export function flowsWithOwnConnector(groups: readonly Group[], outputs: readonly SharedOutput[]): FlowOfGroup[] {
  const ids = new Set(outputs.map((output) => output.id));
  return groups.flatMap((group) =>
    group.flows.filter((flow) => !flow.outputId || !ids.has(flow.outputId)).map((flow) => ({ group, flow })));
}

/** Message format of a flow, as the file of a File Output gets it (JSON, XML, CSV or PLAIN). */
export function flowFormatLabel(flow: Flow, template?: string): string {
  return resolveTemplateFormat(flow.format, template ?? flow.template ?? '').toUpperCase();
}

/**
 * The Message Formats of the enabled flows of a shared output, when they differ: one file holds
 * one format, so the Core refuses to start them. Null when they all match (or there is one flow).
 *
 * @param templates the templates being edited, by flow id (they may be newer than the flows)
 */
export function mixedOutputFormats(
  groups: readonly Group[],
  outputId: string,
  templates: Readonly<Record<string, string>> = {},
): Map<string, string> | null {
  const formats = new Map<string, string>();
  for (const { flow } of flowsOfOutput(groups, outputId)) {
    if (flow.enabled) formats.set(flow.name, flowFormatLabel(flow, templates[flow.id]));
  }
  return new Set(formats.values()).size > 1 ? formats : null;
}

/** Display name of a connector plugin id (the id itself when it is not installed). */
export function connectorName(catalog: readonly ConnectorPluginDescriptor[], pluginId: string): string {
  return catalog.find((descriptor) => descriptor.pluginId === pluginId)?.displayName ?? pluginId;
}

/** Short tag of a connector for the lists: FILE, AMQP, KAFKA... */
export function connectorTag(pluginId: string): string {
  if (pluginId === 'rabbitmq') return 'AMQP';
  return pluginId.toUpperCase().slice(0, 5);
}

/** File size for people: 950 B, 12.4 KB, 3.1 MB. */
export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}
