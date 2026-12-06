import type React from 'react';
import { toast } from 'sonner';
import type { AppAction } from '../reducer';
import type { RecordingResult } from '../../types';
import { CoreCommands } from '../../core/bridge';
import { commandErrorMessage } from '../../core/errorMessage';

export interface RecordingActionContext {
  dispatch: React.Dispatch<AppAction>;
  getConnectionMode: () => string;
  /** Name of the project written in the header of the recording. */
  getProjectName: () => string;
  reportCommandError: (source: string, action: string, error: unknown) => void;
}

const MOCK_MODE_MESSAGE = 'Recording needs the GenSynth core (not available in mock mode).';

/**
 * Arms REC for the next run with a file and the results to keep, or turns it off with null.
 * Not optimistic: the Core checks the folder can be written before accepting it.
 *
 * @returns whether the Core accepted the change
 */
export function updateRecording(ctx: RecordingActionContext) {
  return async (settings: { path: string; results: RecordingResult[] } | null): Promise<boolean> => {
    if (ctx.getConnectionMode() === 'mock') {
      toast.info(MOCK_MODE_MESSAGE);
      return false;
    }
    try {
      const response = await CoreCommands.updateRecording(settings === null
        ? { enabled: false }
        : { enabled: true, path: settings.path, results: settings.results, projectName: ctx.getProjectName() });
      if (response?.recording) {
        ctx.dispatch({ type: 'SET_RECORDING', payload: response.recording });
      }
      return true;
    } catch (error) {
      ctx.reportCommandError('RECORDING', `updateRecording(${settings ? 'on' : 'off'})`, error);
      toast.error(`REC: ${commandErrorMessage(error, 'the change was not applied')}`);
      return false;
    }
  };
}

/**
 * Shows the save dialog of the recording file (desktop app).
 *
 * @returns the chosen .gsrec path, or null when the user cancelled
 */
export function pickRecordingFile(ctx: RecordingActionContext) {
  return async (suggestedPath?: string): Promise<string | null> => {
    try {
      const response = await CoreCommands.pickRecordingFile(suggestedPath);
      return response?.status === 'success' && response.path ? response.path : null;
    } catch (error) {
      ctx.reportCommandError('RECORDING', 'pickRecordingFile', error);
      return null;
    }
  };
}

/** Shows the folder of a saved recording in the file explorer. */
export function openRecordingFolder(ctx: RecordingActionContext) {
  return async (path: string): Promise<void> => {
    if (ctx.getConnectionMode() === 'mock') {
      toast.info(MOCK_MODE_MESSAGE);
      return;
    }
    try {
      await CoreCommands.openRecordingFolder(path);
    } catch (error) {
      ctx.reportCommandError('RECORDING', 'openRecordingFolder', error);
      toast.error(`Could not open the folder: ${commandErrorMessage(error, 'unknown error')}`);
    }
  };
}
