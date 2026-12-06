import { beforeEach, describe, expect, it, vi } from 'vitest';
import { toast } from 'sonner';
import type { AppAction } from '../reducer';
import type { RecordingStatus } from '../../types';

const updateRecordingCommand = vi.fn();
const pickRecordingFileCommand = vi.fn();
const openRecordingFolderCommand = vi.fn();

vi.mock('../../core/bridge', () => ({
  CoreCommands: {
    updateRecording: (payload: unknown) => updateRecordingCommand(payload),
    pickRecordingFile: (path?: string) => pickRecordingFileCommand(path),
    openRecordingFolder: (path: string) => openRecordingFolderCommand(path),
  },
}));
vi.mock('sonner', () => ({ toast: { error: vi.fn(), info: vi.fn() } }));

const { updateRecording, pickRecordingFile, openRecordingFolder } = await import('./recordingActions');

const ARMED: RecordingStatus = { state: 'armed', path: '/tmp/run.gsrec', results: ['sent'], messages: 0, bytes: 0 };

function setup(mode = 'websocket') {
  const dispatched: AppAction[] = [];
  const reportCommandError = vi.fn();
  const ctx = {
    dispatch: (a: AppAction) => dispatched.push(a),
    getConnectionMode: () => mode,
    getProjectName: () => 'planta',
    reportCommandError,
  };
  return { ctx, dispatched, reportCommandError };
}

describe('recordingActions', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('arms REC with the project name and keeps the state the Core answers', async () => {
    updateRecordingCommand.mockResolvedValue({ recording: ARMED });
    const { ctx, dispatched } = setup();

    const accepted = await updateRecording(ctx)({ path: '/tmp/run.gsrec', results: ['sent'] });

    expect(accepted).toBe(true);
    expect(updateRecordingCommand).toHaveBeenCalledWith(
      { enabled: true, path: '/tmp/run.gsrec', results: ['sent'], projectName: 'planta' });
    expect(dispatched).toEqual([{ type: 'SET_RECORDING', payload: ARMED }]);
  });

  it('turns REC off', async () => {
    updateRecordingCommand.mockResolvedValue({ recording: { ...ARMED, state: 'off', path: null } });
    const { ctx } = setup();

    await updateRecording(ctx)(null);

    expect(updateRecordingCommand).toHaveBeenCalledWith({ enabled: false });
  });

  it('shows why the Core refused the change', async () => {
    updateRecordingCommand.mockRejectedValue({ code: 'INVALID_PAYLOAD', message: 'No permission to write in /root' });
    const { ctx, dispatched, reportCommandError } = setup();

    const accepted = await updateRecording(ctx)({ path: '/root/run.gsrec', results: ['sent'] });

    expect(accepted).toBe(false);
    expect(dispatched).toEqual([]);
    expect(reportCommandError).toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith('REC: No permission to write in /root');
  });

  it('needs the Core: nothing is sent in mock mode', async () => {
    const { ctx } = setup('mock');

    expect(await updateRecording(ctx)({ path: '/tmp/run.gsrec', results: ['sent'] })).toBe(false);
    await openRecordingFolder(ctx)('/tmp/run.gsrec');

    expect(updateRecordingCommand).not.toHaveBeenCalled();
    expect(openRecordingFolderCommand).not.toHaveBeenCalled();
    expect(toast.info).toHaveBeenCalledTimes(2);
  });

  it('answers the file chosen in the save dialog, or null when cancelled', async () => {
    const { ctx } = setup('jcef');
    pickRecordingFileCommand.mockResolvedValueOnce({ status: 'success', path: '/tmp/chosen.gsrec' });
    pickRecordingFileCommand.mockResolvedValueOnce({ status: 'cancelled' });

    expect(await pickRecordingFile(ctx)('/tmp/run.gsrec')).toBe('/tmp/chosen.gsrec');
    expect(await pickRecordingFile(ctx)()).toBeNull();
    expect(pickRecordingFileCommand).toHaveBeenCalledWith('/tmp/run.gsrec');
  });

  it('opens the folder of a recording and reports a failure', async () => {
    const { ctx, reportCommandError } = setup();
    openRecordingFolderCommand.mockResolvedValueOnce({ status: 'ok' });
    openRecordingFolderCommand.mockRejectedValueOnce(new Error('no desktop'));

    await openRecordingFolder(ctx)('/tmp/run.gsrec');
    await openRecordingFolder(ctx)('/tmp/run.gsrec');

    expect(openRecordingFolderCommand).toHaveBeenCalledWith('/tmp/run.gsrec');
    expect(reportCommandError).toHaveBeenCalledTimes(1);
    expect(toast.error).toHaveBeenCalledWith('Could not open the folder: no desktop');
  });
});
