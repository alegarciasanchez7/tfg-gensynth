import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Flow, Group, SharedOutput } from '../../../../types';
import { OutputsSection } from './OutputsSection';

const { mockUseApp, toast } = vi.hoisted(() => ({
  mockUseApp: vi.fn(),
  toast: { success: vi.fn(), error: vi.fn() },
}));
vi.mock('../../../../context', () => ({ useApp: () => mockUseApp() }));
vi.mock('sonner', () => ({ toast }));

const flow = (id: string, name: string, outputId: string | null = null): Flow => ({
  id, name, technology: 'file', connectionStatus: 'disconnected', throughput: '0 msg/s', latency: 0, hasError: false,
  interval: 1000, burst: 1, everyTicks: 1, topic: '', host: '', port: 0, enabled: true, outputId,
});
const group = (id: string, name: string, flows: Flow[]): Group => ({
  id, name, status: 'stopped', throughput: '0 msg/s', description: '', threads: 1, outputMode: 'parallel',
  sequentialOrder: 'flow', startDelayTicks: 0, flows, expanded: true, enabled: true,
});
const readings: SharedOutput = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: {} };
const queue: SharedOutput = { id: 'o2', name: 'sensor-queue', technology: 'rabbitmq', connectorConfig: {} };

const actions = { selectOutput: vi.fn(), selectFlow: vi.fn(), deleteOutput: vi.fn(() => Promise.resolve()), clearSelection: vi.fn(), createOutput: vi.fn() };

describe('OutputsSection', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockUseApp.mockReturnValue({
      state: {
        outputs: [readings, queue],
        groups: [
          group('g1', 'Plant A', [flow('f1', 'Temperature', 'o1'), flow('f2', 'Humidity', 'o1')]),
          group('g2', 'Plant B', [flow('f3', 'Flow rate')]),
        ],
        selection: { type: 'output', outputId: 'o1' },
        latestConnectors: [],
        dirtyItems: { groupIds: new Set(), flowIds: new Set(), variableIds: new Set(), outputIds: new Set(['o2']) },
      },
      actions,
    });
  });
  afterEach(cleanup);

  it('lists the shared outputs with their connector, flows and unsaved mark, and opens one', () => {
    render(<OutputsSection />);

    expect(screen.getByText('Shared (2)')).toBeInTheDocument();
    const row = screen.getByText('readings').closest('[role="button"]') as HTMLElement;
    expect(within(row).getByText('FILE')).toBeInTheDocument();
    expect(within(row).getByText('2 flows')).toBeInTheDocument();
    const other = screen.getByText('sensor-queue').closest('[role="button"]') as HTMLElement;
    expect(within(other).getByText('AMQP')).toBeInTheDocument();
    expect(within(other).getByTitle('Unsaved changes')).toBeInTheDocument();

    fireEvent.click(other);
    expect(actions.selectOutput).toHaveBeenCalledWith('o2');
  });

  it('lists the own connector of every other flow when unfolded, and opens its flow', () => {
    render(<OutputsSection />);
    expect(screen.queryByText('Flow rate')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Own connectors \(1\)/ }));
    fireEvent.click(screen.getByText('Flow rate'));

    expect(actions.selectFlow).toHaveBeenCalledWith('g2', 'f3');
  });

  it('refuses to delete an output in use and names its flows', async () => {
    render(<OutputsSection />);
    fireEvent.pointerDown(screen.getByRole('button', { name: 'Actions of output readings' }), { button: 0, ctrlKey: false });
    fireEvent.click(await screen.findByText('Delete output'));

    expect(await screen.findByText('Cannot delete "readings"')).toBeInTheDocument();
    expect(screen.getByText('Plant A / Temperature')).toBeInTheDocument();
    expect(screen.getByText('Plant A / Humidity')).toBeInTheDocument();
    expect(actions.deleteOutput).not.toHaveBeenCalled();
  });

  it('deletes an output that no flow uses once confirmed', async () => {
    render(<OutputsSection />);
    fireEvent.pointerDown(screen.getByRole('button', { name: 'Actions of output sensor-queue' }), { button: 0, ctrlKey: false });
    fireEvent.click(await screen.findByText('Delete output'));
    fireEvent.click(await screen.findByRole('button', { name: 'Delete' }));

    await vi.waitFor(() => expect(actions.deleteOutput).toHaveBeenCalledWith('o2'));
    expect(toast.success).toHaveBeenCalledWith('Output "sensor-queue" deleted');
  });
});
