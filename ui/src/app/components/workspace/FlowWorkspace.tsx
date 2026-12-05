import { useMemo, useState } from 'react';
import {
  Radio, Globe, Wifi, Zap, Cpu, Layers, AlertTriangle,
  CheckCircle, Code2, Hash,
  AlignLeft, RotateCcw, Trash2, Braces, TableProperties, FileCode, FileText
} from 'lucide-react';
import { toast } from 'sonner';
import type { Flow, Group, ConnectionStatus } from '../../types';
import { useApp } from '../../context';
import { TemplateEditor } from './flows/TemplateEditor';
import { TechnicalConfigPanel } from './flows/TechnicalConfigPanel';
import { compareVersions } from '../../context/helpers/connectorHelpers';
import { resolveTemplateFormat, type TemplateFormat } from './flows/templateFormat';
import { switchTemplateFormat, type TemplateFormatOrigin } from './flows/templateConversion';
import { findFlowNameConflict } from '../../core/flowNames';
import type { ConnectorPluginDescriptor } from '../../core/types';
import { formatRate } from '../../core/metricsFormat';
import { commandErrorMessage } from '../../core/errorMessage';
import { normalizeConnectionStatus } from '../../core/entityStatus';

const connCfg: Record<ConnectionStatus, { color: string; bg: string; dot: string; label: string }> = {
  connected:    { color: 'text-emerald-500', bg: 'bg-emerald-500/10 border-emerald-500/40', dot: 'bg-emerald-400', label: 'CONNECTED' },
  disconnected: { color: 'text-slate-400',   bg: 'bg-slate-500/10 border-slate-400/30',    dot: 'bg-slate-400',   label: 'DISCONNECTED' },
  error:        { color: 'text-red-500',     bg: 'bg-red-500/10 border-red-500/40',        dot: 'bg-red-400',     label: 'ERROR' },
  warning:      { color: 'text-amber-500',   bg: 'bg-amber-500/10 border-amber-500/40',    dot: 'bg-amber-400',   label: 'WARNING' },
};

const techIcon: Record<string, React.ReactNode> = {
  Kafka: <Radio size={12} />, HTTP: <Globe size={12} />, MQTT: <Wifi size={12} />,
  WebSocket: <Zap size={12} />, gRPC: <Cpu size={12} />, TCP: <Layers size={12} />,
};

interface FlowWorkspaceProps {
  flow: Flow;
  group: Group;
  template: string;
  onTemplateChange: (t: string) => void;
}

/**
 * Origin of each flow's template while its format buttons are clicked (see TemplateFormatOrigin),
 * kept while GenSynth is open, so going round the formats never changes the message.
 */
const formatOrigins = new Map<string, TemplateFormatOrigin>();

export function FlowWorkspace({ flow, group, template, onTemplateChange }: Readonly<FlowWorkspaceProps>) {
  const conn = connCfg[normalizeConnectionStatus(flow.connectionStatus)];
  const [activeTab, setActiveTab] = useState<'technical' | 'format'>('technical');
  const { state, actions } = useApp();
  const isDirty = state?.dirtyItems?.flowIds?.has(flow.id) ?? false;

  const connectorSelection = state.flowConnectorSelections[flow.id] ?? null;
  const connectorConfig = state.flowConnectorConfigs[flow.id] ?? {};
  const connectorCatalog = state.connectorCatalog;

  const latestConnectorForFlow = useMemo(() => {
    if (connectorSelection) {
      const selected = connectorCatalog.find(
        (descriptor) => descriptor.pluginId === connectorSelection.pluginId && descriptor.pluginVersion === connectorSelection.pluginVersion,
      );
      if (selected) {
        return selected;
      }
    }

    const normalizedTechnology = flow.technology.toLowerCase();
    return connectorCatalog.find((descriptor) => descriptor.pluginId === normalizedTechnology) ?? connectorCatalog[0] ?? null;
  }, [connectorCatalog, connectorSelection, flow.technology]);

  const connectorVersions = useMemo(() => {
    if (!latestConnectorForFlow) {
      return [];
    }

    return connectorCatalog
      .filter((descriptor) => descriptor.pluginId === latestConnectorForFlow.pluginId)
      .sort((left, right) => compareVersions(right.pluginVersion, left.pluginVersion));
  }, [connectorCatalog, latestConnectorForFlow]);

  const availableConnectors = useMemo(() => {
    const byPluginId = new Map<string, ConnectorPluginDescriptor>();
    for (const descriptor of connectorCatalog) {
      if (!byPluginId.has(descriptor.pluginId)) {
        byPluginId.set(descriptor.pluginId, descriptor);
      }
    }
    return Array.from(byPluginId.values()).sort((left, right) =>
      left.displayName.localeCompare(right.displayName) || left.pluginId.localeCompare(right.pluginId)
    );
  }, [connectorCatalog]);

  const selectedHealth = state.connectorHealthSummary.find(
    (entry) => entry.pluginId === (connectorSelection?.pluginId ?? latestConnectorForFlow?.pluginId) && entry.pluginVersion === (connectorSelection?.pluginVersion ?? latestConnectorForFlow?.pluginVersion),
  ) ?? null;

  const currentTemplate = template ?? flow.template ?? '';
  // The chosen format, unless the template is a complete JSON or XML document (File Output flows
  // up to 0.6.0 were stored as "plain" even when their template is JSON)
  const formatMode = useMemo(() => resolveTemplateFormat(flow.format, currentTemplate), [flow.format, currentTemplate]);
  const [draftName, setDraftName] = useState(flow.name);
  const [draftEveryTicks, setDraftEveryTicks] = useState(String(flow.everyTicks));
  const [isDeletingFlow, setIsDeletingFlow] = useState(false);

  // Reset the drafts when the flow (or its saved name / ticks) changes (adjusting state while rendering)
  const [syncedFlow, setSyncedFlow] = useState({ id: flow.id, name: flow.name, everyTicks: flow.everyTicks });
  if (syncedFlow.id !== flow.id || syncedFlow.name !== flow.name || !Object.is(syncedFlow.everyTicks, flow.everyTicks)) {
    setSyncedFlow({ id: flow.id, name: flow.name, everyTicks: flow.everyTicks });
    setDraftName(flow.name);
    setDraftEveryTicks(String(flow.everyTicks));
  }

  // Like an invalid "every N ticks", an empty or duplicate name stays local (with a warning) and is
  // restored on blur: two flows of a group with the same name would write the same output file
  const nameError = draftName.trim()
    ? findFlowNameConflict(group.flows, draftName, flow.id)
    : 'The flow name cannot be empty';

  const handleNameChange = (value: string) => {
    setDraftName(value);
    // The Core stores names trimmed: sending the trimmed name keeps a space being typed in the draft
    const name = value.trim();
    const valid = name !== '' && findFlowNameConflict(group.flows, name, flow.id) === null;
    if (valid && name !== flow.name) {
      handleUpdateConfig({ name });
    }
  };

  const handleEveryTicksChange = (value: string) => {
    setDraftEveryTicks(value);
    const everyTicks = Number(value);
    // Only valid values reach the Core; invalid drafts are restored on blur
    if (Number.isInteger(everyTicks) && everyTicks >= 1 && everyTicks !== flow.everyTicks) {
      handleUpdateConfig({ everyTicks });
    }
  };

  const handleUpdateConfig = (updates: Partial<Omit<Flow, 'id'>>) => {
    // The action rolls the change back and logs it; show the Core's reason (e.g. a duplicate name)
    actions.updateFlowConfig(group.id, flow.id, updates)?.catch((error: unknown) => {
      toast.error(commandErrorMessage(error, 'Unable to update the flow'), { id: `flow-config-error-${flow.id}` });
    });
  };

  const applyTemplateFormat = (content: string, format: TemplateFormat) => {
    onTemplateChange(content);
    handleUpdateConfig({ template: content, format });
  };

  const handleFormatBadgeClick = (mode: TemplateFormat) => {
    // The active format has nothing to convert
    if (mode === formatMode) return;
    const { change, origin } = switchTemplateFormat(formatOrigins.get(flow.id), currentTemplate, formatMode, mode);
    formatOrigins.set(flow.id, origin);
    const toastId = `flow-format-${flow.id}`;
    if (!change.ok) {
      toast.warning(change.reason, { id: toastId });
      return;
    }
    const previous = { content: currentTemplate, format: formatMode };
    applyTemplateFormat(change.content, mode);
    toast.success(change.converted ? `Converted to ${mode.toUpperCase()}` : `Format set to ${mode.toUpperCase()}`, {
      id: toastId,
      action: { label: 'Undo', onClick: () => applyTemplateFormat(previous.content, previous.format) },
    });
  };

  const handleConnectorChange = (pluginId: string) => {
    const descriptor = connectorCatalog
      .filter((entry) => entry.pluginId === pluginId)
      .sort((left, right) => compareVersions(right.pluginVersion, left.pluginVersion))[0];

    if (!descriptor) return;

    actions.setFlowConnectorSelection(flow.id, descriptor.pluginId, descriptor.pluginVersion);
    handleUpdateConfig({ technology: descriptor.pluginId });
  };

  const handleConnectorVersionChange = (pluginVersion: string) => {
    if (!latestConnectorForFlow) return;

    const descriptor = connectorVersions.find((entry) => entry.pluginVersion === pluginVersion);
    if (!descriptor) return;

    actions.setFlowConnectorSelection(flow.id, descriptor.pluginId, descriptor.pluginVersion);
    handleUpdateConfig({ connectorVersion: pluginVersion });
  };

  const handleConnectorConfigChange = (nextConfig: Record<string, unknown>) => {
    actions.setFlowConnectorConfig(flow.id, nextConfig);
    handleUpdateConfig({ connectorConfig: nextConfig });
  };

  const handleDiscard = () => {
    actions.discardItemChanges('flow', flow.id);
    toast.info(`Changes discarded for flow "${flow.name}"`);
  };

  const handleDeleteFlow = async () => {
    const confirmed = window.confirm(`Delete flow "${flow.name}"? This action cannot be undone.`);
    if (!confirmed) return;

    try {
      setIsDeletingFlow(true);
      await actions.deleteFlow(group.id, flow.id);
      actions.selectGroup(group.id);
      toast.success(`Flow "${flow.name}" deleted`);
    } catch (error) {
      const message = commandErrorMessage(error, 'Unable to delete flow');
      toast.error(message);
    } finally {
      setIsDeletingFlow(false);
    }
  };

  return (
    <div className="flex-1 flex flex-col overflow-hidden">
      {/* Flow header */}
      <div className="px-4 py-3 border-b border-[var(--c-br2)] flex items-center gap-3 shrink-0 bg-[var(--c-bg2)]">
        <div className="flex items-center gap-2">
          <span className="text-cyan-500">{techIcon[flow.technology] ?? <Layers size={12} />}</span>
          <span className="text-sm text-[var(--c-tx1)] flex items-center gap-1" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
            {flow.name}
            {isDirty && <span className="text-amber-400 font-bold text-xs" title="Unsaved changes">*</span>}
          </span>
        </div>
        <div className={`flex items-center gap-1.5 px-2 py-0.5 rounded border text-[10px] ${conn.bg} ${conn.color}`}
          style={{ fontFamily: 'JetBrains Mono, monospace' }}>
          <span className={`w-1.5 h-1.5 rounded-full ${conn.dot} ${flow.connectionStatus === 'connected' ? 'animate-pulse' : ''}`} />
          {conn.label}
        </div>
        <span className={`text-xs ${conn.color}`} style={{ fontFamily: 'JetBrains Mono, monospace' }}>
          {formatRate(state.flowMetrics?.[flow.id]?.throughput ?? 0)} msg/s
        </span>
        {flow.hasError && (
          <div className="flex items-center gap-1.5 px-2 py-1 rounded bg-red-500/10 border border-red-500/30 text-[10px] text-red-500"
            style={{ fontFamily: 'JetBrains Mono, monospace' }}>
            <AlertTriangle size={10} /> {flow.errorMessage}
          </div>
        )}
        <div className="ml-auto flex items-center gap-1.5">
          <button
            onClick={handleDiscard}
            disabled={!isDirty}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] text-[var(--c-tx4)] text-[10px] tracking-wider hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)] transition-all disabled:opacity-30 disabled:cursor-not-allowed"
            style={{ fontFamily: 'JetBrains Mono, monospace' }}
            title="Revert flow configuration to last saved state (Ctrl+Z)"
          >
            <RotateCcw size={11} /> Discard
          </button>
          <button
            onClick={handleDeleteFlow}
            disabled={isDeletingFlow}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded border border-red-500/40 bg-red-500/10 text-red-500 text-[10px] tracking-wider hover:bg-red-500/20 transition-all disabled:opacity-50"
            style={{ fontFamily: 'JetBrains Mono, monospace' }}
          >
            <Trash2 size={11} /> {isDeletingFlow ? 'Deleting...' : 'Delete'}
          </button>
        </div>
        {!flow.hasError && flow.connectionStatus === 'connected' && (
          <CheckCircle size={12} className="text-emerald-500" />
        )}
      </div>

      {/* Mobile tab switcher */}
      <div className="flex border-b border-[var(--c-br2)] shrink-0 md:hidden">
        {(['technical', 'format'] as const).map(tab => (
          <button
            key={tab}
            onClick={() => setActiveTab(tab)}
            className={`flex-1 py-1.5 text-[10px] tracking-widest uppercase border-b-2 transition-all ${
              activeTab === tab
                ? 'text-cyan-500 border-cyan-500 bg-[var(--c-bg4)]'
                : 'text-[var(--c-tx4)] border-transparent hover:text-[var(--c-tx2)]'
            }`}
            style={{ fontFamily: 'JetBrains Mono, monospace' }}
          >
            {tab === 'technical' ? 'Technical Config' : 'Message Format'}
          </button>
        ))}
      </div>

      {/* Main content: two columns */}
      <div className="flex-1 flex overflow-hidden">
        {/* LEFT: Technical config */}
        <TechnicalConfigPanel
          flow={flow}
          activeTab={activeTab}
          draftName={draftName}
          setDraftName={handleNameChange}
          nameError={nameError}
          onNameBlur={() => setDraftName(flow.name)}
          draftEveryTicks={draftEveryTicks}
          setDraftEveryTicks={handleEveryTicksChange}
          onEveryTicksBlur={() => setDraftEveryTicks(String(flow.everyTicks))}
          connectorSelection={connectorSelection}
          latestConnectorForFlow={latestConnectorForFlow}
          connectorVersions={connectorVersions}
          availableConnectors={availableConnectors}
          selectedHealth={selectedHealth}
          connectorCatalog={connectorCatalog}
          connectorConfig={connectorConfig}
          onConnectorChange={handleConnectorChange}
          onConnectorVersionChange={handleConnectorVersionChange}
          onConnectorConfigChange={handleConnectorConfigChange}
          onEventLossChange={handleUpdateConfig}
          onOutputChange={(outputId) => handleUpdateConfig({ outputId })}
        />

        {/* RIGHT: Format editor */}
        <div className={`flex flex-col overflow-hidden ${activeTab === 'technical' ? 'hidden md:flex' : 'flex'} flex-1`}>
          <div className="px-4 py-2.5 border-b border-[var(--c-br2)] flex items-center gap-3 shrink-0">
            <span className="text-[10px] text-[var(--c-tx4)] tracking-widest uppercase flex items-center gap-1.5"
              style={{ fontFamily: 'JetBrains Mono, monospace' }}>
              <Code2 size={10} /> Message Format
            </span>
            <div className="flex items-center gap-1 ml-auto">
              {(['json', 'xml', 'csv', 'plain'] as const).map(mode => {
                const icons = {
                  json: <Braces size={10} />,
                  xml: <FileCode size={10} />,
                  csv: <TableProperties size={10} />,
                  plain: <FileText size={10} />,
                };
                return (
                  <button
                    key={mode}
                    onClick={() => handleFormatBadgeClick(mode)}
                    className={`flex items-center gap-1.5 px-2 py-1 rounded text-[10px] tracking-wider transition-all border ${
                      formatMode === mode
                        ? 'bg-cyan-500/15 border-cyan-500/40 text-cyan-500 font-bold'
                        : 'text-[var(--c-tx4)] border-transparent hover:text-[var(--c-tx2)] hover:bg-[var(--c-bg5)]'
                    }`}
                    style={{ fontFamily: 'JetBrains Mono, monospace' }}
                  >
                    {icons[mode]}
                    {mode.toUpperCase()}
                  </button>
                );
              })}
            </div>
          </div>

          {/* Variable hint bar */}
          <div className="px-3 py-1.5 bg-[var(--c-bg1)] border-b border-[var(--c-br2)] flex items-center gap-2 shrink-0">
            <Hash size={9} className="text-cyan-500" />
            <span className="text-[10px] text-[var(--c-tx4)]" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
              Variables: use{' '}
              <code className="text-cyan-500">{'{{scope.name}}'}</code>
              {' · click '}
              <span className="text-cyan-500">→</span>
              {' on any variable to insert'}
            </span>
            <AlignLeft size={9} className="text-[var(--c-tx4)] ml-auto" />
          </div>

          {/* Smart Template Editor */}
          <div className="flex-1 overflow-hidden relative">
            <TemplateEditor
              value={currentTemplate}
              onChange={(val) => {
                onTemplateChange(val);
                handleUpdateConfig({ template: val });
              }}
              variables={state.variables}
              flowId={flow.id}
              groupId={group.id}
              className="absolute inset-0 w-full h-full bg-[var(--c-bg1)]"
            />
          </div>

          {/* Preview label */}
          <div className="px-3 py-1.5 border-t border-[var(--c-br2)] bg-[var(--c-bg2)] flex items-center gap-2 shrink-0">
            <span className="text-[9px] text-[var(--c-tx5)] tracking-widest" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
              LIVE MESSAGES ↓ see the Live tab below
            </span>
          </div>
        </div>
      </div>
    </div>
  );
}
