import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import type { AppAction } from '../reducer';
import { replayAnalysis, openedRecording, replayMessage, replayStatus } from '../../../test/replayFixtures';

const openRecordingCommand = vi.fn();
const closeRecordingCommand = vi.fn();
const getReplayMessagesCommand = vi.fn();
const getReplayAnalysisCommand = vi.fn();
const startReplayCommand = vi.fn();
const stopReplayCommand = vi.fn();
const pauseReplayCommand = vi.fn();

vi.mock('../../core/bridge', () => ({
  CoreCommands: {
    openRecording: (path?: string) => openRecordingCommand(path),
    closeRecording: () => closeRecordingCommand(),
    getReplayMessages: (query: unknown) => getReplayMessagesCommand(query),
    getReplayAnalysis: (query: unknown) => getReplayAnalysisCommand(query),
    startReplay: (request: unknown) => startReplayCommand(request),
    pauseReplay: () => pauseReplayCommand(),
    resumeReplay: () => Promise.resolve({}),
    stopReplay: () => stopReplayCommand(),
  },
}));
vi.mock('sonner', () => ({ toast: { error: vi.fn(), info: vi.fn(), warning: vi.fn() } }));

const { openRecording, closeRecording, getReplayMessages, getReplayAnalysis, startReplay, replayControl } = await import('./replayActions');

function coreError(message: string, code: string, details?: Record<string, unknown>) {
  return Object.assign(new Error(message), { code, details });
}

const REQUEST = {
  fromN: 1, toN: 10, flows: ['f1'], results: ['sent' as const], speed: 'max' as const, passes: 1, outputs: {},
};

function setup(mode = 'websocket') {
  const dispatched: AppAction[] = [];
  const reportCommandError = vi.fn();
  const ctx = {
    dispatch: (a: AppAction) => dispatched.push(a),
    getConnectionMode: () => mode,
    getProjectName: () => 'weather',
    reportCommandError,
  };
  return { ctx, dispatched, reportCommandError };
}

describe('replayActions', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('opens a recording and enters replay mode', async () => {
    const recording = openedRecording();
    openRecordingCommand.mockResolvedValue({ status: 'ok', result: 'recording_opened', recording });
    const { ctx, dispatched } = setup();

    expect(await openRecording(ctx)('/r/run.gsrec')).toBe(true);

    expect(openRecordingCommand).toHaveBeenCalledWith('/r/run.gsrec');
    expect(dispatched).toEqual([{ type: 'SET_REPLAY', payload: recording }]);
  });

  it('stays in the editor when the dialog is cancelled', async () => {
    openRecordingCommand.mockResolvedValue({ status: 'cancelled' });
    const { ctx, dispatched } = setup();

    expect(await openRecording(ctx)()).toBe(false);
    expect(dispatched).toEqual([]);
  });

  it('reports a file that is not a recording', async () => {
    openRecordingCommand.mockRejectedValue(new Error('Not a GenSynth recording: invalid content'));
    const { ctx, reportCommandError } = setup();

    expect(await openRecording(ctx)('/r/fake.gsrec')).toBe(false);

    expect(reportCommandError).toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Not a GenSynth recording'));
  });

  it('does nothing in mock mode', async () => {
    const { ctx } = setup('mock');

    expect(await openRecording(ctx)('/r/run.gsrec')).toBe(false);
    expect(openRecordingCommand).not.toHaveBeenCalled();
    expect(toast.info).toHaveBeenCalled();
  });

  it('goes back to the editor even when the Core cannot be told', async () => {
    closeRecordingCommand.mockRejectedValue(new Error('Disconnected'));
    const { ctx, dispatched, reportCommandError } = setup();

    await closeRecording(ctx)();

    expect(dispatched).toEqual([{ type: 'SET_REPLAY', payload: null }]);
    expect(reportCommandError).toHaveBeenCalled();
  });

  it('reads a page of the feed, or null when it fails', async () => {
    const page = { offset: 0, matched: 1, messages: [replayMessage(1)] };
    getReplayMessagesCommand.mockResolvedValueOnce(page).mockRejectedValueOnce(new Error('No recording is open'));
    const { ctx, reportCommandError } = setup();

    expect(await getReplayMessages(ctx)({ offset: 0, limit: 100, flows: ['f1'] })).toEqual(page);
    expect(getReplayMessagesCommand).toHaveBeenCalledWith({ offset: 0, limit: 100, flows: ['f1'] });
    expect(await getReplayMessages(ctx)({ offset: 0, limit: 100 })).toBeNull();
    expect(reportCommandError).toHaveBeenCalled();
  });

  it('reads the analysis of a range, or null when it fails', async () => {
    const analysis = replayAnalysis();
    getReplayAnalysisCommand.mockResolvedValueOnce({ status: 'ok', result: 'replay_analysis', analysis })
      .mockRejectedValueOnce(new Error('No recording is open'));
    const { ctx, reportCommandError } = setup();

    expect(await getReplayAnalysis(ctx)({ fromN: 1, flows: ['f1'] })).toBe(analysis);
    expect(getReplayAnalysisCommand).toHaveBeenCalledWith({ fromN: 1, flows: ['f1'] });
    expect(await getReplayAnalysis(ctx)({ fromN: 1 })).toBeNull();
    expect(reportCommandError).toHaveBeenCalledWith('REPLAY', 'getReplayAnalysis', expect.any(Error));
  });

  it('starts a replay and shows its status', async () => {
    const status = replayStatus({ state: 'starting' });
    startReplayCommand.mockResolvedValue({ status: 'ok', result: 'replay_started', replay: status });
    const { ctx, dispatched } = setup();

    expect(await startReplay(ctx)(REQUEST)).toEqual({ ok: true });

    expect(startReplayCommand).toHaveBeenCalledWith(REQUEST);
    expect(dispatched).toEqual([{ type: 'SET_REPLAY_STATUS', payload: status }]);
  });

  it('names the output whose password the Core asks for', async () => {
    startReplayCommand.mockRejectedValue(coreError("Output 'broker' needs its password", 'PASSWORD_REQUIRED', { outputId: 'o1', field: 'password' }));
    const { ctx, reportCommandError } = setup();

    expect(await startReplay(ctx)(REQUEST)).toEqual({ ok: false, passwordFor: 'o1' });
    expect(toast.warning).toHaveBeenCalledWith("Output 'broker' needs its password");
    expect(reportCommandError).not.toHaveBeenCalled();
  });

  it('reports a replay that cannot start', async () => {
    startReplayCommand.mockRejectedValue(coreError('A replay is already running', 'REPLAY_RUNNING'));
    const { ctx, reportCommandError } = setup();

    expect(await startReplay(ctx)(REQUEST)).toEqual({ ok: false });
    expect(toast.error).toHaveBeenCalledWith('Could not start the replay: A replay is already running');
    expect(reportCommandError).toHaveBeenCalled();
  });

  it('pauses and stops the replay', async () => {
    const paused = replayStatus({ state: 'paused' });
    pauseReplayCommand.mockResolvedValue({ status: 'ok', replay: paused });
    stopReplayCommand.mockRejectedValue(new Error('Disconnected'));
    const { ctx, dispatched, reportCommandError } = setup();

    await replayControl(ctx)('pause');
    await replayControl(ctx)('resume');
    await replayControl(ctx)('stop');

    expect(dispatched).toEqual([{ type: 'SET_REPLAY_STATUS', payload: paused }]);
    expect(toast.error).toHaveBeenCalledWith('Could not stop the replay: Disconnected');
    expect(reportCommandError).toHaveBeenCalledWith('REPLAY', 'stopReplay', expect.any(Error));
  });
});
