import { describe, it, expect, vi, beforeEach } from 'vitest';
import { toast } from 'sonner';
import type { AppAction } from '../reducer';

const startSystemCommand = vi.fn();
const pauseSystemCommand = vi.fn();
const resumeSystemCommand = vi.fn();

vi.mock('../../core/bridge', () => ({
  CoreCommands: {
    startSystem: () => startSystemCommand(),
    pauseSystem: () => pauseSystemCommand(),
    resumeSystem: () => resumeSystemCommand(),
  },
}));
vi.mock('sonner', () => ({ toast: { error: vi.fn() } }));

const { startSystem, pauseSystem, resumeSystem, togglePause } = await import('./systemActions');

function setup() {
  const dispatched: AppAction[] = [];
  const reportCommandError = vi.fn();
  const action = startSystem((a) => dispatched.push(a), 'websocket', reportCommandError);
  return { action, dispatched, reportCommandError };
}

describe('startSystem', () => {
  beforeEach(() => {
    startSystemCommand.mockReset();
    vi.mocked(toast.error).mockReset();
  });

  it('marks the system as running when the Core accepts the start', async () => {
    startSystemCommand.mockResolvedValue({ status: 'ok' });
    const { action, dispatched } = setup();

    await action();

    expect(dispatched).toEqual([{ type: 'SET_SYSTEM_STATUS', payload: 'running' }]);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('shows why the Core rejected the start and stays stopped', async () => {
    const reason = { code: 'INTERNAL_ERROR', message: "Invalid configuration for variable 'date': Invalid timezone" };
    startSystemCommand.mockRejectedValue(reason);
    const { action, dispatched, reportCommandError } = setup();

    await action();

    expect(dispatched).toEqual([]);
    expect(reportCommandError).toHaveBeenCalledWith('SYSTEM', 'startSystem', reason);
    expect(toast.error).toHaveBeenCalledWith(
      "Cannot start the simulation: Invalid configuration for variable 'date': Invalid timezone",
    );
  });

  it('shows the local validation error without contacting the Core', async () => {
    const reportCommandError = vi.fn();
    const action = startSystem(
      vi.fn(),
      'websocket',
      reportCommandError,
      () => [{ id: 'v1', name: 'a', type: 'numeric', scope: 'global', config: { pattern: 'FORMULA', formula: '{{missing}}' } }],
      () => [],
      () => ({}),
    );

    await action();

    expect(startSystemCommand).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledTimes(1);
    expect(vi.mocked(toast.error).mock.calls[0][0]).toMatch(/^Cannot start the simulation: /);
  });

  it('rejects a template that reads one item of a list that is not FIXED_SUBSET', async () => {
    const reportCommandError = vi.fn();
    const action = startSystem(
      vi.fn(),
      'websocket',
      reportCommandError,
      () => [{ id: 'l1', name: 'colors', type: 'list', scope: 'group', groupId: 'g1', config: { selectionStrategy: 'SEQUENTIAL' } }],
      () => [{ id: 'g1', name: 'G', flows: [{ id: 'f1', name: 'F', template: 'saved' }] }] as never,
      () => ({ f1: '{"c": "{{group.colors.item1}}"}' }),
    );

    await action();

    expect(startSystemCommand).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith(
      "Cannot start the simulation: Invalid item reference in flow 'F': Variable 'colors' uses strategy 'SEQUENTIAL' (not 'FIXED_SUBSET') and cannot be referenced with sub-item index (.itemX).",
    );
  });

  it('starts when every reference is valid', async () => {
    startSystemCommand.mockResolvedValue({ status: 'ok' });
    const dispatched: AppAction[] = [];
    const action = startSystem(
      (a) => dispatched.push(a),
      'websocket',
      vi.fn(),
      () => [
        { id: 'a', name: 'a', type: 'numeric', scope: 'global', config: { pattern: 'FORMULA', formula: '[b] * [pi]' } },
        { id: 'b', name: 'b', type: 'numeric', scope: 'global', config: {} },
      ],
      () => [{ id: 'g1', name: 'G', flows: [{ id: 'f1', name: 'F', template: '{{a}} {{uuid}}' }] }] as never,
    );

    await action();

    expect(dispatched).toEqual([{ type: 'SET_SYSTEM_STATUS', payload: 'running' }]);
  });
});

describe('pauseSystem and resumeSystem', () => {
  beforeEach(() => {
    pauseSystemCommand.mockReset();
    resumeSystemCommand.mockReset();
  });

  it('marks the system as paused, then as running again', async () => {
    pauseSystemCommand.mockResolvedValue({ status: 'ok' });
    resumeSystemCommand.mockResolvedValue({ status: 'ok' });
    const dispatched: AppAction[] = [];
    const report = vi.fn();

    await pauseSystem((a) => dispatched.push(a), 'websocket', report)();
    await resumeSystem((a) => dispatched.push(a), 'websocket', report)();

    expect(pauseSystemCommand).toHaveBeenCalledTimes(1);
    expect(resumeSystemCommand).toHaveBeenCalledTimes(1);
    expect(dispatched).toEqual([
      { type: 'SET_SYSTEM_STATUS', payload: 'paused' },
      { type: 'SET_SYSTEM_STATUS', payload: 'running' },
    ]);
    expect(report).not.toHaveBeenCalled();
  });

  it('keeps the status and reports the error when the Core refuses the pause', async () => {
    const error = new Error('The simulation is not running');
    pauseSystemCommand.mockRejectedValue(error);
    const dispatched: AppAction[] = [];
    const report = vi.fn();

    await pauseSystem((a) => dispatched.push(a), 'websocket', report)();

    expect(dispatched).toEqual([]);
    expect(report).toHaveBeenCalledWith('SYSTEM', 'pauseSystem', error);
  });

  it('pauses without the Core in mock mode', async () => {
    const dispatched: AppAction[] = [];
    await pauseSystem((a) => dispatched.push(a), 'mock', vi.fn())();
    expect(pauseSystemCommand).not.toHaveBeenCalled();
    expect(dispatched).toEqual([{ type: 'SET_SYSTEM_STATUS', payload: 'paused' }]);
  });
});

describe('togglePause', () => {
  it('pauses while running, resumes while paused and does nothing while stopped', async () => {
    const pause = vi.fn(() => Promise.resolve());
    const resume = vi.fn(() => Promise.resolve());

    await togglePause('running', pause, resume)();
    await togglePause('paused', pause, resume)();
    await togglePause('stopped', pause, resume)();

    expect(pause).toHaveBeenCalledTimes(1);
    expect(resume).toHaveBeenCalledTimes(1);
  });
});
