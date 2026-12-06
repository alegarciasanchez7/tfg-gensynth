import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Flow, Group, SharedOutput } from '../../../types';
import { OutputField } from './OutputField';

const { mockUseApp } = vi.hoisted(() => ({ mockUseApp: vi.fn() }));
vi.mock('../../../context', () => ({ useApp: () => mockUseApp() }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

const flow = (id: string, name: string, outputId: string | null, template = '{"v": 1}', format: Flow['format'] = 'json'): Flow => ({
  id, name, technology: 'file', connectionStatus: 'disconnected', throughput: '0 msg/s', latency: 0, hasError: false,
  interval: 1000, burst: 1, everyTicks: 1, topic: '', host: '', port: 0, enabled: true, outputId, template, format,
});
const readings: SharedOutput = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: { fileName: '' } };
const queue: SharedOutput = { id: 'o2', name: 'queue', technology: 'file', connectorConfig: {} };
const actions = { selectOutput: vi.fn(), createOutput: vi.fn() };

function renderField(current: Flow, others: Flow[] = [], outputs: SharedOutput[] = [readings, queue]) {
  const group: Group = {
    id: 'g1', name: 'Plant', status: 'stopped', throughput: '0 msg/s', description: '', threads: 1, outputMode: 'parallel',
    sequentialOrder: 'flow', startDelayTicks: 0, flows: [current, ...others], expanded: true, enabled: true,
  };
  mockUseApp.mockReturnValue({
    state: {
      outputs,
      groups: [group],
      formatTemplates: {},
      connectorCatalog: [],
      latestConnectors: [{
        pluginId: 'file', displayName: 'File Output', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false,
        fields: [{ key: 'fileName', type: 'TEXT', label: 'File name', tooltip: '', required: false, defaultValue: null, placeholder: 'Output name', options: [] }],
      }],
    },
    actions,
  });
  const onChange = vi.fn();
  render(<OutputField flow={current} onChange={onChange} />);
  return onChange;
}

describe('OutputField', () => {
  beforeEach(() => vi.clearAllMocks());
  afterEach(cleanup);

  it('shows the output of the flow and points it to another one', () => {
    const onChange = renderField(flow('f1', 'Temperature', 'o1'));

    expect(screen.getByLabelText('Output')).toHaveValue('o1');
    fireEvent.change(screen.getByLabelText('Output'), { target: { value: 'o2' } });
    expect(onChange).toHaveBeenCalledWith('o2');
  });

  it('summarises the output, names the other flows and opens the output', () => {
    renderField(flow('f1', 'Temperature', 'o1'), [flow('f2', 'Pressure', 'o1')]);

    expect(screen.getByText('File name: Output name')).toBeInTheDocument();
    expect(screen.getByText('Also used by Pressure')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Edit output/ }));
    expect(actions.selectOutput).toHaveBeenCalledWith('o1');
  });

  it('opens the New output dialog from the select', () => {
    const onChange = renderField(flow('f1', 'Temperature', 'o1'));
    fireEvent.change(screen.getByLabelText('Output'), { target: { value: '__new__' } });

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(onChange).not.toHaveBeenCalled();
  });

  it('warns when the flows of the output use different Message Formats', () => {
    renderField(flow('f1', 'Humidity', 'o1', 'h,{{n}}', 'csv'), [flow('f2', 'Temperature', 'o1')]);

    expect(screen.getByRole('alert')).toHaveTextContent("This flow's Message Format is CSV");
    expect(screen.getByRole('alert')).toHaveTextContent('Humidity: CSV, Temperature: JSON');
  });

  it('says when its output no longer exists', () => {
    renderField(flow('f1', 'Temperature', 'gone'));

    expect(screen.getByRole('alert')).toHaveTextContent('Its output no longer exists');
  });
});
