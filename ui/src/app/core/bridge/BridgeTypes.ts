import type {
  CoreMessage,
  UICommand,
  UICommandType,
  SystemStatusPayload,
  MetricsPayload,
  LogPayload,
  GroupState,
  FlowMetricsPayload,
  VariableState,
  ConnectorPluginDescriptor,
  TracePayload,
  PluginValidationResultPayload,
  PluginInstallResultPayload,
  RestartRequiredPayload,
  RollbackReportPayload,
  InitialStatePayload,
  UpdateStatusPayload,
  OpenProjectRequestedPayload,
  OutputMonitorPayload,
} from '../types';
import type { ProjectSettings, RecordingOpened, RecordingSaved, RecordingStatus, ReplayStatus, SharedOutput } from '../../types';

export type EventCallback<T = unknown> = (data: T) => void;

export type PendingCommand = {
  resolve: (value: unknown) => void;
  reject: (error: Error) => void;
  timerId: number;
  command: UICommand;
  attempts: number;
  onResponse?: (payload: unknown) => void;
};

export const SUPPORTED_COMMANDS = new Set<UICommandType>([
  'START_SYSTEM',
  'STOP_SYSTEM',
  'PAUSE_SYSTEM',
  'RESUME_SYSTEM',
  'START_GROUP',
  'STOP_GROUP',
  'GET_INITIAL_STATE',
  'LOAD_STATE',
  'SAVE_STATE',
  'GET_CONNECTOR_CATALOG',
  'GET_LATEST_CONNECTOR',
  'SUBSCRIBE_METRICS',
  'UNSUBSCRIBE_METRICS',
  'CREATE_GROUP',
  'DELETE_GROUP',
  'UPDATE_GROUP_CONFIG',
  'REORDER_GROUPS',
  'CREATE_FLOW',
  'DELETE_FLOW',
  'UPDATE_FLOW_CONFIG',
  'CREATE_VARIABLE',
  'DELETE_VARIABLE',
  'UPDATE_VARIABLE',
  'VALIDATE_PLUGIN',
  'INSTALL_PLUGIN',
  'UNINSTALL_PLUGIN',
  'IMPORT_STATE',
  'PICK_DIRECTORY',
  'CLONE_GROUP',
  'CLONE_FLOW',
  'EXPORT_STATE',
  'PAUSE_GROUP',
  'UI_LOG',
  'UPDATE_SETTINGS',
  'UPDATE_OUTPUT_FOLDER',
  'OPEN_OUTPUT_FOLDER',
  'CHECK_FOR_UPDATES',
  'INSTALL_UPDATE',
  'CANCEL_UPDATE',
  'CLOSE_WINDOW',
  'CREATE_OUTPUT',
  'UPDATE_OUTPUT',
  'DELETE_OUTPUT',
  'SUBSCRIBE_OUTPUT_MONITOR',
  'UNSUBSCRIBE_OUTPUT_MONITOR',
  'OPEN_OUTPUT_FILE',
  'UPDATE_RECORDING',
  'PICK_RECORDING_FILE',
  'OPEN_RECORDING_FOLDER',
  'OPEN_RECORDING',
  'CLOSE_RECORDING',
  'GET_REPLAY_MESSAGES',
  'GET_REPLAY_ANALYSIS',
  'START_REPLAY',
  'PAUSE_REPLAY',
  'RESUME_REPLAY',
  'STOP_REPLAY',
]);

/**
 * Commands answered only when the user closes a native file or folder dialog (desktop app).
 * They never time out and are never sent again: the user may take as long as needed, and a
 * second send would open a second dialog over the first one. A lost connection still rejects them.
 */
export const USER_DIALOG_COMMANDS: ReadonlySet<UICommandType> = new Set<UICommandType>([
  'LOAD_STATE',
  'SAVE_STATE',
  'PICK_DIRECTORY',
  'PICK_RECORDING_FILE',
  // Its open dialog (desktop), then reading the whole file, which takes a while for large recordings
  'OPEN_RECORDING',
  // Reads every message of the range: may take longer than the timeout for millions of them
  'GET_REPLAY_ANALYSIS',
]);

export interface EventMap {
  'connected': undefined;
  'disconnected': { reason: string };
  'error': { error: Error; commandId?: string; code?: string; details?: Record<string, unknown>; recoverable?: boolean };
  'system-status': SystemStatusPayload;
  'metrics': MetricsPayload;
  'log': LogPayload;
  'groups-update': GroupState[];
  'flows-metrics': FlowMetricsPayload[];
  'variables-update': VariableState[];
  /** One variable that changed (UPDATE_VARIABLE), instead of the whole list. */
  'variable-changed': VariableState;
  'initial-state': InitialStatePayload;
  'connector-catalog': ConnectorPluginDescriptor[];
  'message': CoreMessage;
  'trace': TracePayload;
  'plugin-validation-result': PluginValidationResultPayload;
  'plugin-install-result': PluginInstallResultPayload;
  'restart-required': RestartRequiredPayload;
  'rollback-report': RollbackReportPayload;
  'settings-update': ProjectSettings;
  'update-status': UpdateStatusPayload;
  'open-project-requested': OpenProjectRequestedPayload;
  /** The user closed the desktop window: confirm it (unsaved changes) and answer with CLOSE_WINDOW. */
  'close-requested': Record<string, never>;
  /** The outputs of the project changed (OUTPUTS_UPDATE): the whole list. */
  'outputs-update': SharedOutput[];
  /** New messages of a live monitor the UI subscribed to. */
  'output-monitor': OutputMonitorPayload;
  /** REC changed (armed, off) or a recording made progress (every second while it runs). */
  'recording-status': RecordingStatus;
  /** A recording was closed (STOP): its file and totals. */
  'recording-saved': RecordingSaved;
  /** A recording was opened: the app goes to replay mode. */
  'recording-opened': RecordingOpened;
  /** The open recording was closed: the app goes back to the editor. */
  'recording-closed': Record<string, never>;
  'replay-status': ReplayStatus;
  'NATIVE_FILE_DROPPED': { filename: string; base64: string };
}
