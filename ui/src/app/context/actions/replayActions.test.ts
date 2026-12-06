import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import type { AppAction } from '../reducer';
import { openedRecording, replayMessage } from '../../../test/replayFixtures';

const openRecordingCommand = vi.fn();
const closeRecordingCommand = vi.fn();
const getReplayMessagesCommand = vi.fn();

vi.mock('../../core/bridge', () => ({
  CoreCommands: {
    openRecording: (path?: string) => openRecordingCommand(path),
    closeRecording: () => closeRecordingCommand(),
    getReplayMessages: (query: unknown) => getReplayMessagesCommand(query),
  },
}));
vi.mock('sonner', () => ({ toast: { error: vi.fn(), info: vi.fn() } }));

const { openRecording, closeRecording, getReplayMessages } = await import('./replayActions');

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
});
