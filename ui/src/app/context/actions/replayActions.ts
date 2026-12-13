import { toast } from 'sonner';
import type { RecordingActionContext } from './recordingActions';
import type { ReplayAnalysis } from '../../types';
import type {
  GetReplayAnalysisCommandPayload, GetReplayMessagesCommandPayload, ReplayMessagesResponsePayload, ReplayStatusResponsePayload, StartReplayCommandPayload,
} from '../../core/types';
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

/**
 * Reads the Analysis of a range of the open recording.
 *
 * @returns the analysis, or null when it could not be read (already reported)
 */
export function getReplayAnalysis(ctx: RecordingActionContext) {
  return async (query: GetReplayAnalysisCommandPayload): Promise<ReplayAnalysis | null> => {
    try {
      return (await CoreCommands.getReplayAnalysis(query)).analysis;
    } catch (error) {
      ctx.reportCommandError('REPLAY', 'getReplayAnalysis', error);
      return null;
    }
  };
}

/** What happened to a RERUN: started, or refused (with the output whose password is needed). */
export type StartReplayResult = { ok: true } | { ok: false; passwordFor?: string };

function errorField(error: unknown, field: 'code' | 'details'): unknown {
  return typeof error === 'object' && error !== null && field in error ? (error as Record<string, unknown>)[field] : undefined;
}

function showStatus(ctx: RecordingActionContext, response: ReplayStatusResponsePayload | undefined) {
  if (response?.replay) ctx.dispatch({ type: 'SET_REPLAY_STATUS', payload: response.replay });
}

/**
 * Sends a range of the open recording again. An output whose password was not saved is
 * refused with PASSWORD_REQUIRED: the result names it, so the UI can ask for it.
 */
export function startReplay(ctx: RecordingActionContext) {
  return async (request: StartReplayCommandPayload): Promise<StartReplayResult> => {
    try {
      showStatus(ctx, await CoreCommands.startReplay(request));
      return { ok: true };
    } catch (error) {
      const message = commandErrorMessage(error, 'unknown error');
      if (errorField(error, 'code') === 'PASSWORD_REQUIRED') {
        const details = errorField(error, 'details') as { outputId?: unknown } | undefined;
        toast.warning(message);
        return { ok: false, passwordFor: typeof details?.outputId === 'string' ? details.outputId : undefined };
      }
      ctx.reportCommandError('REPLAY', 'startReplay', error);
      toast.error(`Could not start the replay: ${message}`);
      return { ok: false };
    }
  };
}

const CONTROLS = {
  pause: () => CoreCommands.pauseReplay(),
  resume: () => CoreCommands.resumeReplay(),
  stop: () => CoreCommands.stopReplay(),
};

/** Pauses, resumes or stops the replay. */
export function replayControl(ctx: RecordingActionContext) {
  return async (control: keyof typeof CONTROLS): Promise<void> => {
    try {
      showStatus(ctx, await CONTROLS[control]());
    } catch (error) {
      ctx.reportCommandError('REPLAY', `${control}Replay`, error);
      toast.error(`Could not ${control} the replay: ${commandErrorMessage(error, 'unknown error')}`);
    }
  };
}
