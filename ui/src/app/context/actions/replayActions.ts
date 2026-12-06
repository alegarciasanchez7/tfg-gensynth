import { toast } from 'sonner';
import type { RecordingActionContext } from './recordingActions';
import type { GetReplayMessagesCommandPayload, ReplayMessagesResponsePayload } from '../../core/types';
import { CoreCommands } from '../../core/bridge';
import { commandErrorMessage } from '../../core/errorMessage';

const MOCK_MODE_MESSAGE = 'Replay needs the GenSynth core (not available in mock mode).';

/**
 * Opens a recording in replay mode. Without a path the desktop app shows its open dialog; the
 * browser needs the path typed by the user (the Core reads the file on this computer).
 *
 * @returns whether a recording was opened
 */
export function openRecording(ctx: RecordingActionContext) {
  return async (filePath?: string): Promise<boolean> => {
    if (ctx.getConnectionMode() === 'mock') {
      toast.info(MOCK_MODE_MESSAGE);
      return false;
    }
    try {
      const response = await CoreCommands.openRecording(filePath);
      if (response?.status === 'cancelled' || !response?.recording) return false;
      ctx.dispatch({ type: 'SET_REPLAY', payload: response.recording });
      return true;
    } catch (error) {
      ctx.reportCommandError('REPLAY', 'openRecording', error);
      toast.error(`Could not open the recording: ${commandErrorMessage(error, 'unknown error')}`);
      return false;
    }
  };
}

/** Closes the open recording and goes back to the editor. */
export function closeRecording(ctx: RecordingActionContext) {
  return async (): Promise<void> => {
    try {
      await CoreCommands.closeRecording();
    } catch (error) {
      // Back to the editor anyway: the Core refuses nothing here, the connection may be lost
      ctx.reportCommandError('REPLAY', 'closeRecording', error);
    }
    ctx.dispatch({ type: 'SET_REPLAY', payload: null });
  };
}

/**
 * Reads a page of the replay feed.
 *
 * @returns the page, or null when it could not be read (already reported)
 */
export function getReplayMessages(ctx: RecordingActionContext) {
  return async (query: GetReplayMessagesCommandPayload): Promise<ReplayMessagesResponsePayload | null> => {
    try {
      return await CoreCommands.getReplayMessages(query);
    } catch (error) {
      ctx.reportCommandError('REPLAY', 'getReplayMessages', error);
      return null;
    }
  };
}
