import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { OutputMonitorPayload } from '../../../core/types';
import type { MonitorMessage } from '../../../types';
import { LiveMonitor } from './LiveMonitor';
import { MONITOR_CAPACITY, withBatch } from './useOutputMonitor';

const { handlers, subscribe, unsubscribe, openOutputFile, toastError } = vi.hoisted(() => ({
  handlers: new Map<string, (payload: unknown) => void>(),
  subscribe: vi.fn(() => Promise.resolve()),
  unsubscribe: vi.fn(() => Promise.resolve()),
  openOutputFile: vi.fn(),
  toastError: vi.fn(),
}));
vi.mock('../../../core/bridge', () => ({
  bridge: {
    on: (event: string, handler: (payload: unknown) => void) => {
      handlers.set(event, handler);
      return () => handlers.delete(event);
    },
  },
  CoreCommands: { subscribeOutputMonitor: subscribe, unsubscribeOutputMonitor: unsubscribe, openOutputFile },
}));
vi.mock('sonner', () => ({ toast: { error: toastError } }));

function message(seq: number, flowId = 'f1', result: MonitorMessage['result'] = 'sent'): MonitorMessage {
  return { seq, time: 0, tick: seq, flowId, flowName: flowId === 'f1' ? 'Temperature' : 'Pressure', groupName: 'Plant', result, message: `m${seq}`, truncated: false };
}

function batch(payload: Partial<OutputMonitorPayload>) {
  act(() => handlers.get('output-monitor')?.({ outputId: 'o1', reset: false, messages: [], ...payload }));
}

const shownMessages = () =>
  screen.queryAllByRole('row').slice(1).map((row) => (row as HTMLTableRowElement).cells[4].textContent);

describe('LiveMonitor', () => {
  beforeEach(() => {
    handlers.clear();
    vi.clearAllMocks();
  });
  afterEach(cleanup);

  it('subscribes while shown, again after a reconnection, and unsubscribes when it goes', () => {
    const { unmount } = render(<LiveMonitor target={{ outputId: 'o1' }} />);
    expect(subscribe).toHaveBeenCalledWith({ outputId: 'o1' });

    act(() => handlers.get('connected')?.(undefined));
    expect(subscribe).toHaveBeenCalledTimes(2);

    unmount();
    expect(unsubscribe).toHaveBeenCalledWith({ outputId: 'o1' });
  });

  it('shows the messages of its target newest first and ignores other targets', () => {
    render(<LiveMonitor target={{ outputId: 'o1' }} />);
    batch({ reset: true, messages: [message(1), message(2, 'f2', 'dropped')] });
    batch({ messages: [message(3)] });
    batch({ outputId: 'other', messages: [message(9)] });

    expect(shownMessages()).toEqual(['m3', 'm2', 'm1']);
    expect(screen.getByText('2 sent · 1 dropped · 0 failed')).toBeInTheDocument();
  });

  it('keeps the shown messages while paused, and catches up on resume', () => {
    render(<LiveMonitor target={{ outputId: 'o1' }} />);
    batch({ reset: true, messages: [message(1)] });
    fireEvent.click(screen.getByRole('button', { name: /Pause/ }));
    batch({ messages: [message(2)] });

    expect(shownMessages()).toEqual(['m1']);
    expect(screen.getByText('Ⅱ PAUSED')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Resume/ }));
    expect(shownMessages()).toEqual(['m2', 'm1']);
  });

  it('clears what is shown and keeps showing the new messages', () => {
    render(<LiveMonitor target={{ outputId: 'o1' }} />);
    batch({ reset: true, messages: [message(1), message(2)] });
    fireEvent.click(screen.getByRole('button', { name: /Clear/ }));
    batch({ messages: [message(3)] });

    expect(shownMessages()).toEqual(['m3']);
  });

  it('filters by flow', () => {
    render(<LiveMonitor target={{ outputId: 'o1' }} flows={[{ id: 'f1', name: 'Temperature' }, { id: 'f2', name: 'Pressure' }]} />);
    batch({ reset: true, messages: [message(1), message(2, 'f2')] });
    fireEvent.change(screen.getByLabelText('Filter by flow'), { target: { value: 'f2' } });

    expect(shownMessages()).toEqual(['m2']);
  });

  it('shows the file of a File Output and opens it through the Core', async () => {
    openOutputFile.mockRejectedValueOnce(new Error('This computer cannot open files'));
    render(<LiveMonitor target={{ outputId: 'o1' }} />);
    batch({ reset: true, file: { path: '/out/readings_2026.json', bytes: 2048, messages: 12 } });

    expect(screen.getByText('/out/readings_2026.json')).toBeInTheDocument();
    expect(screen.getByText('2.0 KB · 12 messages')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /Open file/ }));
    expect(openOutputFile).toHaveBeenCalledWith({ outputId: 'o1' });
    await vi.waitFor(() => expect(toastError).toHaveBeenCalledWith('This computer cannot open files'));
  });

  it('keeps at most the capacity of the Core, the newest messages', () => {
    const many = Array.from({ length: MONITOR_CAPACITY }, (_, index) => message(index + 1));
    const next = withBatch(many, { reset: false, messages: [message(MONITOR_CAPACITY + 1)] });

    expect(next).toHaveLength(MONITOR_CAPACITY);
    expect(next[0].seq).toBe(2);
    expect(withBatch(many, { reset: true, messages: [message(500)] })).toEqual([message(500)]);
  });
});
