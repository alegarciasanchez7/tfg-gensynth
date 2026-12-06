import type { AppState, AppAction } from './appReducer';

/**
 * Replay mode: the recording open (RECORDING_OPENED) or none (RECORDING_CLOSED, editor).
 */
export function replayReducer(state: AppState, action: AppAction): AppState {
  if (action.type === 'SET_REPLAY') {
    return { ...state, replay: action.payload };
  }
  return state;
}
