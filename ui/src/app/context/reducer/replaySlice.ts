import type { AppState, AppAction } from './appReducer';

/**
 * Replay mode: the recording open (RECORDING_OPENED) or none (RECORDING_CLOSED, editor), and the
 * progress of its RERUN (REPLAY_STATUS).
 */
export function replayReducer(state: AppState, action: AppAction): AppState {
  switch (action.type) {
    case 'SET_REPLAY':
      return { ...state, replay: action.payload };
    case 'SET_REPLAY_STATUS':
      return { ...state, replayStatus: action.payload };
    default:
      return state;
  }
}
