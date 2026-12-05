import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Flow, Group, SharedOutput } from '../../../types';
import { SendsToSection } from './SendsToSection';

const { mockUseApp } = vi.hoisted(() => ({ mockUseApp: vi.fn() }));
vi.mock('../../../context', () => ({ useApp: () => mockUseApp() }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

const flow = (id: string, name: string, outputId: string | null, template = '{"v": 1}', format: Flow['format'] = 'json'): Flow => ({
  id, name, technology: 'file', connectionStatus: 'disconnected', throughput: '0 msg/s', latency: 0, hasError: false,
  interval: 1000, burst: 1, everyTicks: 1, topic: '', host: '', port: 0, enabled: true, outputId, template, format,
});
const readings: SharedOutput = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: { fileName: '' } };
const actions = { selectOutput: vi.fn(), createOutput: vi.fn() };

function renderSection(current: Flow, others: Flow[] = [], outputs: SharedOutput[] = [readings]) {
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
        fields: [{ key: 'fileName', type: 'TEXT', label: 'File name', tooltip: '', required: false, defaultValue: null, placeholder: 'Flow name', options: [] }],
      }],
    },
    actions,
  });
  const onChange = vi.fn();
  render(<SendsToSection flow={current} onChange={onChange}><div>OWN CONNECTOR FIELDS</div></SendsToSection>);
  return onChange;
}

describe('SendsToSection', () => {
  beforeEach(() => vi.clearAllMocks());
  afterEach(cleanup);

  it('shows the own connector fields until Shared output is chosen, which picks the first output', () => {
    const onChange = renderSection(flow('f1', 'Temperature', null));
    expect(screen.getByText('OWN CONNECTOR FIELDS')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('radio', { name: 'Shared output' }));
    expect(onChange).toHaveBeenCalledWith('o1');
  });

  it('summarises the output, names the other flows and goes back to its own connector', () => {
    const onChange = renderSection(flow('f1', 'Temperature', 'o1'), [flow('f2', 'Pressure', 'o1')]);

    expect(screen.queryByText('OWN CONNECTOR FIELDS')).not.toBeInTheDocument();
    expect(screen.getByText('File name: Flow name')).toBeInTheDocument();
    expect(screen.getByText('Also used by Pressure')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Edit output/ }));
    expect(actions.selectOutput).toHaveBeenCalledWith('o1');

    fireEvent.click(screen.getByRole('radio', { name: 'Own connector' }));
    expect(onChange).toHaveBeenCalledWith(null);
  });

  it('warns when the flows of the output use different Message Formats', () => {
    renderSection(flow('f1', 'Humidity', 'o1', 'h,{{n}}', 'csv'), [flow('f2', 'Temperature', 'o1')]);

    expect(screen.getByRole('alert')).toHaveTextContent("This flow's Message Format is CSV");
    expect(screen.getByRole('alert')).toHaveTextContent('Humidity: CSV, Temperature: JSON');
  });

  it('says when its output no longer exists', () => {
    renderSection(flow('f1', 'Temperature', 'gone'));

    expect(screen.getByRole('alert')).toHaveTextContent('Its shared output no longer exists');
  });
});
