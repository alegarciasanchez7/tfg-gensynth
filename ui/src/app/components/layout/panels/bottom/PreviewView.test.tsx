import { act, fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { OutputMonitorPayload } from '../../../../core/types';
import { PreviewView } from './PreviewView';

const { mockUseApp, handlers, subscribe, unsubscribe } = vi.hoisted(() => ({
  mockUseApp: vi.fn(),
  handlers: new Map<string, (payload: unknown) => void>(),
  subscribe: vi.fn(() => Promise.resolve()),
  unsubscribe: vi.fn(() => Promise.resolve()),
}));
vi.mock('../../../../context', () => ({ useApp: () => mockUseApp() }));
vi.mock('../../../../core/bridge', () => ({
  bridge: {
    on: (event: string, handler: (payload: unknown) => void) => {
      handlers.set(event, handler);
      return () => handlers.delete(event);
    },
  },
  CoreCommands: { subscribeOutputMonitor: subscribe, unsubscribeOutputMonitor: unsubscribe, openOutputFile: vi.fn() },
}));

const groups = [
  {
    id: 'g1',
    name: 'G',
    flows: [
      { id: 'f1', name: 'Flow 1', template: '{"n": {{n}}}', outputId: 'o1' },
      { id: 'f2', name: 'Flow 2', template: '{"m": {{n}}}' },
    ],
  },
];
const selectOutput = vi.fn();

function monitor(payload: Partial<OutputMonitorPayload>) {
  act(() => handlers.get('output-monitor')?.({ reset: false, messages: [], ...payload }));
}

describe('PreviewView (Live tab)', () => {
  beforeEach(() => {
    handlers.clear();
    vi.clearAllMocks();
    mockUseApp.mockReturnValue({
      state: { groups, outputs: [{ id: 'o1', name: 'readings', technology: 'file', connectorConfig: {} }], selection: { type: 'none' }, flowMetrics: {} },
      actions: { selectOutput },
    });
  });

  it('watches the first flow and shows its template', () => {
    render(<PreviewView running={false} />);

    expect(subscribe).toHaveBeenCalledWith({ flowId: 'f1' });
    expect(screen.getByText('{"n": {{n}}}')).toBeInTheDocument();
  });

  it('shows the last messages of the flow, newest first, with their result', () => {
    render(<PreviewView running />);
    monitor({
      flowId: 'f1',
      reset: true,
      messages: [
        { seq: 1, time: 0, tick: 1, flowId: 'f1', flowName: 'Flow 1', groupName: 'G', result: 'sent', message: '{"n": 1}', truncated: false },
        { seq: 2, time: 0, tick: 2, flowId: 'f1', flowName: 'Flow 1', groupName: 'G', result: 'failed', error: 'Publish failed: down', message: '{"n": 2}', truncated: false },
      ],
    });

    const items = screen.getAllByRole('listitem');
    expect(items[0]).toHaveTextContent('failed{"n": 2} — Publish failed: down');
    expect(items[1]).toHaveTextContent('sent{"n": 1}');
  });

  it('links a flow of a shared output to the monitor of the whole output', () => {
    render(<PreviewView running={false} />);

    expect(screen.getByText('→ readings (shared output)')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Whole output/ }));
    expect(selectOutput).toHaveBeenCalledWith('o1');
  });

  it('watches another flow when it is chosen, and stops watching the first one', () => {
    render(<PreviewView running={false} />);
    fireEvent.click(screen.getByRole('button', { name: 'Flow 2' }));

    expect(unsubscribe).toHaveBeenCalledWith({ flowId: 'f1' });
    expect(subscribe).toHaveBeenLastCalledWith({ flowId: 'f2' });
    expect(screen.queryByText('→ readings (shared output)')).not.toBeInTheDocument();
  });
});
