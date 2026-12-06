import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ConnectorPluginDescriptor } from '../../core/types';
import type { Flow, Group, SharedOutput } from '../../types';
import { OutputWorkspace } from './OutputWorkspace';

const { mockUseApp, subscribe } = vi.hoisted(() => ({
  mockUseApp: vi.fn(),
  subscribe: vi.fn(() => Promise.resolve()),
}));
vi.mock('../../context', () => ({ useApp: () => mockUseApp() }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
vi.mock('../../core/bridge', () => ({
  bridge: { on: () => () => undefined },
  CoreCommands: { subscribeOutputMonitor: subscribe, unsubscribeOutputMonitor: vi.fn(() => Promise.resolve()), openOutputFile: vi.fn() },
}));

const flow = (id: string, name: string, template: string, format: Flow['format']): Flow => ({
  id, name, technology: 'file', connectionStatus: 'disconnected', throughput: '0 msg/s', latency: 0, hasError: false,
  interval: 1000, burst: 1, everyTicks: 1, topic: '', host: '', port: 0, enabled: true, outputId: 'o1', template, format,
});
const group = (flows: Flow[]): Group => ({
  id: 'g1', name: 'Plant A', status: 'stopped', throughput: '0 msg/s', description: '', threads: 1, outputMode: 'parallel',
  sequentialOrder: 'flow', startDelayTicks: 0, flows, expanded: true, enabled: true,
});
const fileConnector: ConnectorPluginDescriptor = {
  pluginId: 'file', displayName: 'File Output', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false,
  fields: [{ key: 'fileName', type: 'TEXT', label: 'File name', tooltip: '', required: false, defaultValue: null, placeholder: 'Flow name', options: [] }],
};
const output: SharedOutput = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: { fileName: '' } };

const actions = {
  updateOutput: vi.fn(() => Promise.resolve()),
  deleteOutput: vi.fn(() => Promise.resolve()),
  selectFlow: vi.fn(),
  clearSelection: vi.fn(),
  discardItemChanges: vi.fn(),
};

function renderWorkspace(flows: Flow[], outputs: SharedOutput[] = [output]) {
  mockUseApp.mockReturnValue({
    state: {
      groups: flows.length ? [group(flows)] : [],
      outputs,
      latestConnectors: [fileConnector],
      connectorCatalog: [fileConnector],
      formatTemplates: {},
      flowMetrics: {},
      dirtyItems: { groupIds: new Set(), flowIds: new Set(), variableIds: new Set(), outputIds: new Set() },
    },
    actions,
  });
  return render(<OutputWorkspace output={outputs[0]} />);
}

describe('OutputWorkspace', () => {
  beforeEach(() => vi.clearAllMocks());
  afterEach(cleanup);

  it('lists the flows that use the output and opens one', () => {
    renderWorkspace([flow('f1', 'Temperature', '{"t": 1}', 'json')]);

    expect(screen.getByText('Flows using this output (1)')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Temperature/ }));
    expect(actions.selectFlow).toHaveBeenCalledWith('g1', 'f1');
  });

  it('turns Delete off while flows use the output', () => {
    renderWorkspace([flow('f1', 'Temperature', '{"t": 1}', 'json')]);

    expect(screen.getByRole('button', { name: /Delete/ })).toBeDisabled();
    expect(screen.getByText('Delete is off while flows use it: in use by 1 flow.')).toBeInTheDocument();
  });

  it('warns when its flows use different Message Formats', () => {
    renderWorkspace([flow('f1', 'Temperature', '{"t": 1}', 'json'), flow('f2', 'Humidity', 'h,{{n}}', 'csv')]);

    expect(screen.getByRole('alert')).toHaveTextContent('Temperature: JSON, Humidity: CSV');
    expect(screen.getByRole('alert')).toHaveTextContent('START will refuse them until they match');
  });

  it('does not warn about Message Formats for a queue, which takes any format', () => {
    const queue: SharedOutput = { id: 'o1', name: 'queue', technology: 'rabbitmq', connectorConfig: {} };
    renderWorkspace([flow('f1', 'Temperature', '{"t": 1}', 'json'), flow('f2', 'Humidity', 'h,{{n}}', 'csv')], [queue]);

    expect(screen.queryByText(/START will refuse them/)).not.toBeInTheDocument();
  });

  it('applies a valid new name and keeps a taken one local', () => {
    renderWorkspace([], [output, { id: 'o2', name: 'Queue', technology: 'file', connectorConfig: {} }]);
    const name = screen.getByLabelText('Output name');

    fireEvent.change(name, { target: { value: 'queue' } });
    expect(screen.getByText('Another output has this name · not applied')).toBeInTheDocument();
    fireEvent.change(name, { target: { value: 'measures' } });

    expect(actions.updateOutput).toHaveBeenCalledTimes(1);
    expect(actions.updateOutput).toHaveBeenCalledWith('o1', { name: 'measures' });
  });

  it('sends connector setting changes to the output', () => {
    renderWorkspace([]);
    fireEvent.change(screen.getByLabelText(/File name/), { target: { value: 'plant' } });

    expect(actions.updateOutput).toHaveBeenCalledWith('o1', { connectorConfig: { fileName: 'plant' } });
  });

  it('watches what the output sends on the Live tab', () => {
    renderWorkspace([flow('f1', 'Temperature', '{"t": 1}', 'json')]);
    fireEvent.click(screen.getByRole('tab', { name: 'Live' }));

    expect(subscribe).toHaveBeenCalledWith({ outputId: 'o1' });
    expect(screen.getByText('No messages yet. They appear here as soon as its flows send.')).toBeInTheDocument();
  });
});
