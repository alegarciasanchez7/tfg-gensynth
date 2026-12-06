import type { AppState, AppAction } from './appReducer';

export function systemReducer(state: AppState, action: AppAction): AppState {
  switch (action.type) {
    case 'SET_CONNECTED':
      return { 
        ...state, 
        isConnected: action.payload.connected,
        connectionMode: action.payload.mode,
      };

    case 'SET_SYSTEM_STATUS':
      return { ...state, systemStatus: action.payload };

    case 'SET_SESSION_OUTPUT_DIR':
      return state.sessionOutputDir === action.payload ? state : { ...state, sessionOutputDir: action.payload };

    case 'SET_RECORDING':
      // An 'off' status keeps the results last chosen, so the popover proposes them again
      return {
        ...state,
        recording: action.payload.state === 'off' && action.payload.results.length === 0
          ? { ...action.payload, results: state.recording.results }
          : action.payload,
      };

    case 'SET_LAST_RECORDING':
      return { ...state, lastRecording: action.payload };

    default:
      return state;
  }
}
