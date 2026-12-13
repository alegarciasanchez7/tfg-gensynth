import type { Group, OutputMode, MessageFormat, MonitorFileInfo, MonitorMessage, MonitorTarget, OutputFolderInfo, ProjectSettings, RecordingOpened, RecordingResult, RecordingStatus, ReplayAnalysis, ReplayMessage, ReplayStatus, SharedOutput, TickSettings, Variable, VariableScope } from '../types';

/**
 * Tipos para la comunicación con el Core Java
 * Estos tipos definen la estructura de los mensajes entre la UI y el núcleo
 */

// ─────────────────────────────────────────────────────────────
// Versionado del contrato
// ─────────────────────────────────────────────────────────────

export const CORE_PROTOCOL_VERSION = '1.0.0';

// ─────────────────────────────────────────────────────────────
// Mensajes del Core → UI
// ─────────────────────────────────────────────────────────────

export type CoreMessageType =
  | 'SYSTEM_STATUS'
  | 'GROUPS_UPDATE'
  | 'FLOWS_METRICS'
  | 'METRICS_UPDATE'
  | 'LOG_ENTRY'
  | 'VARIABLE_UPDATE'
  | 'VARIABLE_CHANGED'
  | 'INITIAL_STATE'
  | 'CONNECTION_STATUS'
  | 'ERROR'
  | 'TRACE_EVENT'
  | 'BRIDGE_TIMEOUT'
  | 'BRIDGE_RECONNECTING'
  | 'BRIDGE_RECONNECT_EXHAUSTED'
  | 'PLUGIN_VALIDATION_RESULT'
  | 'PLUGIN_INSTALL_RESULT'
  | 'RESTART_REQUIRED'
  | 'ROLLBACK_REPORT'
  | 'SETTINGS_UPDATE'
  | 'UPDATE_STATUS'
  | 'OPEN_PROJECT_REQUESTED'
  | 'CLOSE_REQUESTED'
  | 'OUTPUTS_UPDATE'
  | 'OUTPUT_MONITOR'
  | 'RECORDING_STATUS'
  | 'RECORDING_SAVED'
  | 'PICK_RECORDING_FILE_RESULT'
  | 'RECORDING_OPENED'
  | 'RECORDING_CLOSED'
  | 'REPLAY_STATUS';

export interface CoreMessage<T = unknown> {
  type: CoreMessageType;
  timestamp: number;
  protocolVersion?: string;
  commandId?: string; // For correlation
  payload: T;
}

export interface CoreCommandErrorPayload {
  commandId?: string;
  clientRequestId?: string; // Re-emitted by backend for CREATE_* correlation
  status: 'error';
  code:
    | 'INVALID_ENVELOPE'
    | 'INVALID_PAYLOAD'
    | 'UNSUPPORTED_COMMAND'
    | 'NOT_FOUND'
    | 'PROTOCOL_VERSION_MISMATCH'
    | 'INTERNAL_ERROR'
    | 'BRIDGE_TIMEOUT'
    | 'BRIDGE_RECONNECTING'
    | 'BRIDGE_RECONNECT_EXHAUSTED';
  message: string;
  details?: Record<string, unknown>;
  recoverable?: boolean;
}

export interface CoreCommandOkPayload {
  commandId?: string;
  clientRequestId?: string; // Re-emitted by backend for CREATE_* correlation
  /**
   * 'ok' for plain acks. A `*_created` response carries the created entity, so it keeps the
   * entity's own status (e.g. a group's 'stopped'): only 'error' marks a failure.
   */
  status: 'ok' | GroupState['status'];
  result?: string;
}

export interface SystemStatusPayload {
  status: 'running' | 'paused' | 'stopped' | 'processing';
  uptime: number;
  totalMessages: number;
  messagesPerSecond: number;
  /** Folder of the current (or last) session, kept after STOP; null before the first START. */
  sessionOutputDir?: string | null;
}

export interface RollbackReportPayload {
  pluginId: string;
  message: string;
  timestamp: number;
}

export interface MetricsPayload {
  cpu: number;
  memory: number;
  /** Heap the JVM has reserved now, in MB. */
  heap: number;
  /** Most heap the JVM may reserve, in MB (absent in older cores). */
  maxHeap?: number;
  threads: number;
  messagesPerSecond: number;
  totalMessages: number;
  networkUp: number;
  networkDown: number;
  uptime: number;
  activeConnections: number;
  errorCount: number;
  /** Measured global ticks per second (optional for older cores). */
  ticksPerSecond?: number;
  /** Ticks emitted since the system was started (optional for older cores). */
  totalTicks?: number;
}

/** Live metrics of one flow (entry of FLOWS_METRICS). */
export interface FlowMetricsPayload {
  flowId: string;
  groupId: string;
  /** Measured messages per second. */
  throughput: number;
  /** Messages generated since the group started. */
  generated: number;
  /** Messages whose publish completed without error. */
  sent: number;
  /** Messages that could not be sent (generation or publish error). */
  failed: number;
  /** Messages generated but lost on purpose by the flow's event loss (never sent). */
  dropped?: number;
  latency: number;
  errorRate: number;
  connectionStatus: 'connected' | 'disconnected' | 'error' | 'warning';
  lastError?: string;
}

/** FLOWS_METRICS event: sent every second while the system runs, and after start/stop/pause. */
export interface FlowsMetricsPayload {
  flows: FlowMetricsPayload[];
}

export interface LogPayload {
  id: string;
  timestamp: string;
  level: 'info' | 'warn' | 'error' | 'debug' | 'data';
  source: string;
  message: string;
  commandId?: string; // Correlated command
}

export interface TracePayload {
  commandId: string;
  type: 'START' | 'END';
  operation: string;
  timestamp: number;
  durationMs?: number;
  status?: 'ok' | 'error';
}

/** Input type of a connector field. Mirrors FieldType in gensynth-plugin-api. */
export type ConnectorFieldType = 'TEXT' | 'PASSWORD' | 'INTEGER' | 'DECIMAL' | 'BOOLEAN' | 'SELECT';

/** One configuration field declared by a connector plugin (ConnectorField in gensynth-plugin-api). */
export interface ConnectorFieldDescriptor {
  key: string;
  type: ConnectorFieldType;
  label: string;
  /** Help shown next to the label (empty if none). */
  tooltip: string;
  required: boolean;
  /** Shown in the collapsed "Advanced options" section (plugin API 1.1; absent from older cores). */
  advanced?: boolean;
  /** String, number or boolean depending on the type; null if none. */
  defaultValue: string | number | boolean | null;
  placeholder: string;
  min?: number;
  max?: number;
  /** Choices of a SELECT field (empty for other types). */
  options: { value: string; label: string }[];
}

/** A loaded connector plugin, with its fields in display order. */
export interface ConnectorPluginDescriptor {
  pluginId: string;
  displayName: string;
  pluginVersion: string;
  description: string;
  /** Plugin API version provided by the Core. */
  apiVersion: string;
  fields: ConnectorFieldDescriptor[];
  external: boolean;
}

// ─────────────────────────────────────────────────────────────
// Mensajes de la UI → Core (Comandos)
// ─────────────────────────────────────────────────────────────

export type UICommandType =
  | 'START_SYSTEM'
  | 'STOP_SYSTEM'
  | 'PAUSE_SYSTEM'
  | 'RESUME_SYSTEM'
  | 'START_GROUP'
  | 'STOP_GROUP'
  | 'PAUSE_GROUP'
  | 'CLONE_GROUP'
  | 'CLONE_FLOW'
  | 'UPDATE_GROUP_CONFIG'
  | 'REORDER_GROUPS'
  | 'UPDATE_FLOW_CONFIG'
  | 'UPDATE_VARIABLE'
  | 'CREATE_GROUP'
  | 'DELETE_GROUP'
  | 'CREATE_FLOW'
  | 'DELETE_FLOW'
  | 'CREATE_VARIABLE'
  | 'DELETE_VARIABLE'
  | 'GET_INITIAL_STATE'
  | 'LOAD_STATE'
  | 'SAVE_STATE'
  | 'GET_CONNECTOR_CATALOG'
  | 'GET_LATEST_CONNECTOR'
  | 'SUBSCRIBE_METRICS'
  | 'UNSUBSCRIBE_METRICS'
  | 'VALIDATE_PLUGIN'
  | 'INSTALL_PLUGIN'
  | 'UNINSTALL_PLUGIN'
  | 'IMPORT_STATE'
  | 'PICK_DIRECTORY'
  | 'EXPORT_STATE'
  | 'UI_LOG'
  | 'UPDATE_SETTINGS'
  | 'UPDATE_OUTPUT_FOLDER'
  | 'OPEN_OUTPUT_FOLDER'
  | 'CHECK_FOR_UPDATES'
  | 'INSTALL_UPDATE'
  | 'CANCEL_UPDATE'
  | 'CLOSE_WINDOW'
  | 'CREATE_OUTPUT'
  | 'UPDATE_OUTPUT'
  | 'DELETE_OUTPUT'
  | 'SUBSCRIBE_OUTPUT_MONITOR'
  | 'UNSUBSCRIBE_OUTPUT_MONITOR'
  | 'OPEN_OUTPUT_FILE'
  | 'UPDATE_RECORDING'
  | 'PICK_RECORDING_FILE'
  | 'OPEN_RECORDING_FOLDER'
  | 'OPEN_RECORDING'
  | 'CLOSE_RECORDING'
  | 'GET_REPLAY_MESSAGES'
  | 'GET_REPLAY_ANALYSIS'
  | 'START_REPLAY'
  | 'PAUSE_REPLAY'
  | 'RESUME_REPLAY'
  | 'STOP_REPLAY';

export interface StartGroupCommandPayload {
  groupId: string;
}

export interface StopGroupCommandPayload {
  groupId: string;
}

export interface PauseGroupCommandPayload {
  groupId: string;
}

export interface CreateGroupCommandPayload {
  /** Explicit id (e.g. to restore a discarded deletion); generated by the Core if omitted. */
  groupId?: string;
  name: string;
  threads?: number;
  outputMode?: string;
  /** 'flow' | 'random' | 'generated'; any other value is rejected with INVALID_PAYLOAD. */
  sequentialOrder?: string;
  /** Ticks to wait after START (integer >= 0, missing = 0). */
  startDelayTicks?: number;
  description?: string;
  clientRequestId?: string; // For optimistic UI correlation
}

export interface DeleteGroupCommandPayload {
  groupId: string;
}

export interface CloneGroupCommandPayload {
  groupId: string;
  count: number;
  namingPattern?: string;
}

export interface CloneFlowCommandPayload {
  groupId: string;
  flowId: string;
  count: number;
  namingPattern?: string;
}

export interface CreateFlowCommandPayload {
  groupId: string;
  name: string;
  technology: string;
  host: string;
  port: number;
  topic?: string;
  interval?: number;
  burst?: number;
  everyTicks?: number;
  /** Event loss: percentage (0-100) of generated messages dropped at random (0 = off). */
  lossPercent?: number;
  /** Event loss: outage cycle length in ticks (integer >= 0, 0 = off). */
  outageEveryTicks?: number;
  /** Event loss: ticks lost at the end of every outage cycle (integer >= 0, 0 = off). */
  outageDurationTicks?: number;
  template?: string;
  format?: MessageFormat;
  connectorConfig?: Record<string, unknown>;
  /** Output to send to. Without it, the Core creates one named after the flow with technology and connectorConfig. */
  outputId?: string | null;
  /** Explicit id (e.g. to restore a discarded deletion); generated by the Core if omitted. */
  flowId?: string;
  /**
   * When the name is already used in the group, rename it with the clone rule (`<name> (k)`, smallest
   * free k >= 2) instead of failing; the response carries the final name. Default false.
   */
  autoRename?: boolean;
  clientRequestId?: string; // For optimistic UI correlation
}

export interface DeleteFlowCommandPayload {
  flowId: string;
  groupId: string;
}

export interface UpdateGroupCommandPayload {
  groupId: string;
  name?: string;
  threads?: number;
  /** 'parallel' | 'sequential'; any other value is rejected with INVALID_PAYLOAD. */
  outputMode?: string;
  /** 'flow' | 'random' | 'generated'; applied the next time the group starts. */
  sequentialOrder?: string;
  /** New order of the group's flows (applied at once); flows not listed keep their order after them. */
  flowIds?: string[];
  /** Ticks to wait after START (integer >= 0); applied the next time the group starts. */
  startDelayTicks?: number;
  description?: string;
  enabled?: boolean;
}

export interface UpdateFlowCommandPayload {
  flowId: string;
  groupId: string;
  name?: string;
  technology?: string;
  host?: string;
  port?: number;
  topic?: string;
  interval?: number;
  burst?: number;
  everyTicks?: number;
  /** Event loss: percentage (0-100) of generated messages dropped at random (0 = off). */
  lossPercent?: number;
  /** Event loss: outage cycle length in ticks (integer >= 0, 0 = off). */
  outageEveryTicks?: number;
  /** Event loss: ticks lost at the end of every outage cycle (integer >= 0, 0 = off). */
  outageDurationTicks?: number;
  template?: string;
  format?: MessageFormat;
  connectorConfig?: Record<string, unknown>;
  /** Output to send to; it cannot be null, and technology/connectorConfig are refused (they belong to the output). Applies on the next start. */
  outputId?: string | null;
  enabled?: boolean;
}

/** CREATE_OUTPUT: a new output. The name must be unique and the connector installed. */
export interface CreateOutputCommandPayload {
  name: string;
  technology: string;
  connectorConfig?: Record<string, unknown>;
  /** Explicit id (e.g. to restore a discarded deletion); generated by the Core if omitted. */
  outputId?: string;
  clientRequestId?: string;
}

/** UPDATE_OUTPUT: changes an output; connection settings apply the next time its flows start. */
export interface UpdateOutputCommandPayload {
  outputId: string;
  name?: string;
  technology?: string;
  connectorConfig?: Record<string, unknown>;
}

/** DELETE_OUTPUT: refused with OUTPUT_IN_USE (and the flows in `details.flows`) while flows use it. */
export interface DeleteOutputCommandPayload {
  outputId: string;
}

/** A flow that uses an output, in the details of an OUTPUT_IN_USE error. */
export interface OutputUserPayload {
  groupId: string;
  groupName: string;
  flowId: string;
  flowName: string;
}

/**
 * OUTPUT_MONITOR: messages of the live monitor of an output or a flow. The first one after
 * SUBSCRIBE_OUTPUT_MONITOR has `reset: true` and what the Core keeps; the next ones only new messages.
 */
export interface OutputMonitorPayload {
  outputId?: string;
  flowId?: string;
  reset: boolean;
  messages: MonitorMessage[];
  /** The file being written, when the output is a File Output and its flows run. */
  file?: MonitorFileInfo;
}

export interface CreateVariableCommandPayload {
  name: string;
  type: string;
  scope: VariableScope;
  flowId?: string;
  groupId?: string;
  variableId?: string;
  config?: Record<string, unknown>;
  clientRequestId?: string; // For optimistic UI correlation
}

export interface DeleteVariableCommandPayload {
  variableId: string;
}

export interface UpdateVariableCommandPayload {
  variableId: string;
  name?: string;
  type?: string;
  scope?: VariableScope;
  /** `null` clears the reference (e.g. when reverting to a global variable). */
  flowId?: string | null;
  groupId?: string | null;
  config?: Record<string, unknown>;
}

export interface GetLatestConnectorCommandPayload {
  pluginId: string;
}

export interface ImportStateCommandPayload {
  /** The groups of the project file, as the UI holds them. */
  groups: Group[];
  /** The variables of the project file, as the UI holds them. */
  variables: Variable[];
  /** Project settings; the Core falls back to the defaults when omitted. */
  settings?: ProjectSettings;
  /** Outputs; none when omitted. */
  outputs?: SharedOutput[];
}

/** At least one of the two settings. */
export interface UpdateSettingsCommandPayload {
  tick?: TickSettings;
  groupsMode?: OutputMode;
}

/** New order of the groups (applied at once); groups not listed keep their order after them. */
export interface ReorderGroupsCommandPayload {
  groupIds: string[];
}

export interface UpdateOutputFolderCommandPayload {
  /** Absolute folder, or null to go back to the default one. */
  path: string | null;
}

export interface InstallUpdateCommandPayload {
  /** Version the user accepted; the Core checks again that it is still the latest. */
  version: string;
}

/** Ack of CHECK_FOR_UPDATES. Mirrors UpdateCheck#toPayload in the Core, plus support info. */
export interface UpdateCheckPayload {
  status?: string;
  result?: string;
  currentVersion?: string | null;
  /** False in development builds, in the browser or on systems without an installer. */
  supported: boolean;
  /** Why updates are not supported. */
  reason?: string;
  available: boolean;
  latestVersion?: string;
  releaseUrl?: string;
  assetName?: string | null;
  assetSize?: number;
}

/** UPDATE_STATUS event: progress of an update the user started. */
export interface UpdateStatusPayload {
  phase: 'downloading' | 'verifying' | 'installing' | 'failed' | 'cancelled';
  version: string | null;
  receivedBytes: number;
  totalBytes: number;
  message?: string;
}

/** Ack of OPEN_OUTPUT_FOLDER: the folder shown in the file explorer. */
export interface OpenOutputFolderResponsePayload {
  status?: string;
  result?: string;
  path?: string;
}

/** Ack of UPDATE_OUTPUT_FOLDER. */
export interface OutputFolderResponsePayload {
  status?: string;
  result?: string;
  outputFolder?: OutputFolderInfo;
}


export interface ExportStateCommandPayload {
  filePath: string;
}

/**
 * Response of the state file commands (SAVE_STATE, LOAD_STATE, EXPORT_STATE, IMPORT_STATE).
 * `filePath` is the absolute path written/read by the Core when known (desktop mode).
 */
export interface StateFileResponsePayload {
  status: 'ok' | 'cancelled' | 'error';
  result?: string;
  filePath?: string;
  /** Desktop LOAD_STATE of a .gsrec file: it was opened in replay mode (result 'recording_opened'). */
  recording?: RecordingOpened;
}

/**
 * LOAD_STATE in desktop mode: with `filePath`, that file is loaded without the file dialog
 * (a project sent by the command line or opened with a double click).
 */
export interface LoadStatePayload {
  filePath?: string;
}

/**
 * OPEN_PROJECT_REQUESTED: the desktop window must open this project file (`edit` in the
 * command line, a double click on a `.gsynth`), or a new project when there is no `filePath`.
 */
export interface OpenProjectRequestedPayload {
  filePath?: string;
}

/**
 * CLOSE_WINDOW: answer of the desktop UI to CLOSE_REQUESTED. `confirmed: true` closes the window;
 * `confirmed: false` tells the Core the user is being asked (unsaved changes).
 */
export interface CloseWindowCommandPayload {
  confirmed: boolean;
}

export interface UILogCommandPayload {
  level: 'info' | 'warn' | 'error' | 'debug' | 'data';
  source: string;
  message: string;
}

/**
 * UPDATE_RECORDING: arms REC for the next run (`enabled: true`, an absolute `.gsrec` path and at
 * least one result) or turns it off. Refused with SIMULATION_RUNNING while the simulation runs.
 */
export interface UpdateRecordingCommandPayload {
  enabled: boolean;
  path?: string;
  results?: RecordingResult[];
  /** Written in the header of the recording. */
  projectName?: string;
}

/** Answer of UPDATE_RECORDING: the new REC state. */
export interface UpdateRecordingResponsePayload {
  recording: RecordingStatus;
}

/** PICK_RECORDING_FILE (desktop): the save dialog of the recording, starting at this path. */
export interface PickRecordingFileCommandPayload {
  suggestedPath?: string;
}

/** Answer of PICK_RECORDING_FILE: the chosen .gsrec path, or cancelled. */
export interface PickRecordingFileResponsePayload {
  status: 'success' | 'cancelled';
  path?: string;
}

/** OPEN_RECORDING_FOLDER: shows the folder of a saved recording in the file explorer. */
export interface OpenRecordingFolderCommandPayload {
  path: string;
}

/** OPEN_RECORDING: opens a .gsrec in replay mode; without filePath the desktop app shows its open dialog. */
export interface OpenRecordingCommandPayload {
  filePath?: string;
}

/** Answer of OPEN_RECORDING: the opened recording, or cancelled (desktop dialog). */
export interface OpenRecordingResponsePayload {
  status: 'ok' | 'cancelled';
  result?: string;
  recording?: RecordingOpened;
}

/** GET_REPLAY_MESSAGES: rows of the replay feed among the messages that pass the filters. */
export interface GetReplayMessagesCommandPayload {
  /** First row of the filtered list, from 0. */
  offset: number;
  /** Most rows, up to 500. */
  limit: number;
  /** Flows to keep (empty or missing = all). */
  flows?: string[];
  /** Results to keep (empty or missing = all). */
  results?: RecordingResult[];
  /** Text the message must contain (case-insensitive). */
  text?: string;
}

/** START_REPLAY: sends a range of the open recording again (RERUN). */
export interface StartReplayCommandPayload {
  /** First message, from 1. */
  fromN: number;
  /** Last message (included). */
  toN: number;
  /** Flows to send (empty = all). */
  flows: string[];
  /** Results of the recording to send (empty = all). */
  results: RecordingResult[];
  /** Original pace (times factor), as fast as possible, or a fixed rate. */
  speed: 'pace' | 'max' | 'rate';
  factor?: number;
  /** Messages per second, with speed 'rate'. */
  rate?: number;
  /** How many times to send the range; null = until stopped. */
  passes: number | null;
  /** Settings of the outputs by id that replace the recorded ones (passwords included). */
  outputs: Record<string, Record<string, unknown>>;
}

/** Answer of START_REPLAY, PAUSE_REPLAY, RESUME_REPLAY and STOP_REPLAY: the replay after it. */
export interface ReplayStatusResponsePayload {
  result?: string;
  replay?: ReplayStatus;
}

/** GET_REPLAY_ANALYSIS: the Analysis of a range of the open recording, for some of its flows. */
export interface GetReplayAnalysisCommandPayload {
  /** First message, from 1 (default 1). */
  fromN?: number;
  /** Last message (default the last one). */
  toN?: number;
  /** Flows to take (empty or missing = all). */
  flows?: string[];
}

/** Answer of GET_REPLAY_ANALYSIS. */
export interface ReplayAnalysisResponsePayload {
  result?: string;
  analysis: ReplayAnalysis;
}

/** Answer of GET_REPLAY_MESSAGES. */
export interface ReplayMessagesResponsePayload {
  offset: number;
  /** How many messages pass the filters. */
  matched: number;
  messages: ReplayMessage[];
}

export interface UICommandPayloadMap {
  START_SYSTEM: undefined;
  STOP_SYSTEM: undefined;
  PAUSE_SYSTEM: undefined;
  RESUME_SYSTEM: undefined;
  START_GROUP: StartGroupCommandPayload;
  STOP_GROUP: StopGroupCommandPayload;
  PAUSE_GROUP: PauseGroupCommandPayload;
  CLONE_GROUP: CloneGroupCommandPayload;
  CLONE_FLOW: CloneFlowCommandPayload;
  UPDATE_GROUP_CONFIG: UpdateGroupCommandPayload;
  REORDER_GROUPS: ReorderGroupsCommandPayload;
  UPDATE_FLOW_CONFIG: UpdateFlowCommandPayload;
  UPDATE_VARIABLE: UpdateVariableCommandPayload;
  CREATE_GROUP: CreateGroupCommandPayload;
  DELETE_GROUP: DeleteGroupCommandPayload;
  CREATE_FLOW: CreateFlowCommandPayload;
  DELETE_FLOW: DeleteFlowCommandPayload;
  CREATE_VARIABLE: CreateVariableCommandPayload;
  DELETE_VARIABLE: DeleteVariableCommandPayload;
  GET_INITIAL_STATE: undefined;
  LOAD_STATE: LoadStatePayload | undefined;
  SAVE_STATE: undefined;
  GET_CONNECTOR_CATALOG: undefined;
  GET_LATEST_CONNECTOR: GetLatestConnectorCommandPayload;
  SUBSCRIBE_METRICS: undefined;
  UNSUBSCRIBE_METRICS: undefined;
  VALIDATE_PLUGIN: ValidatePluginCommandPayload;
  INSTALL_PLUGIN: InstallPluginCommandPayload;
  UNINSTALL_PLUGIN: UninstallPluginCommandPayload;
  IMPORT_STATE: ImportStateCommandPayload;
  PICK_DIRECTORY: undefined;
  EXPORT_STATE: ExportStateCommandPayload;
  UI_LOG: UILogCommandPayload;
  UPDATE_SETTINGS: UpdateSettingsCommandPayload;
  UPDATE_OUTPUT_FOLDER: UpdateOutputFolderCommandPayload;
  OPEN_OUTPUT_FOLDER: undefined;
  CHECK_FOR_UPDATES: undefined;
  INSTALL_UPDATE: InstallUpdateCommandPayload;
  CANCEL_UPDATE: undefined;
  CLOSE_WINDOW: CloseWindowCommandPayload;
  CREATE_OUTPUT: CreateOutputCommandPayload;
  UPDATE_OUTPUT: UpdateOutputCommandPayload;
  DELETE_OUTPUT: DeleteOutputCommandPayload;
  SUBSCRIBE_OUTPUT_MONITOR: MonitorTarget;
  UNSUBSCRIBE_OUTPUT_MONITOR: MonitorTarget | Record<string, never>;
  OPEN_OUTPUT_FILE: MonitorTarget;
  UPDATE_RECORDING: UpdateRecordingCommandPayload;
  PICK_RECORDING_FILE: PickRecordingFileCommandPayload | undefined;
  OPEN_RECORDING_FOLDER: OpenRecordingFolderCommandPayload;
  OPEN_RECORDING: OpenRecordingCommandPayload | undefined;
  CLOSE_RECORDING: undefined;
  GET_REPLAY_MESSAGES: GetReplayMessagesCommandPayload;
  GET_REPLAY_ANALYSIS: GetReplayAnalysisCommandPayload;
  START_REPLAY: StartReplayCommandPayload;
  PAUSE_REPLAY: undefined;
  RESUME_REPLAY: undefined;
  STOP_REPLAY: undefined;
}

export interface UICommand<T extends UICommandType = UICommandType> {
  type: T;
  id: string; // Backward compatibility
  commandId: string; // Normalized correlation ID
  protocolVersion: string;
  payload?: UICommandPayloadMap[T];
}

export interface GroupConfigPayload {
  groupId: string;
  name?: string;
  threads?: number;
  outputMode?: string;
  sequentialOrder?: string;
  description?: string;
}

export interface FlowConfigPayload {
  flowId: string;
  groupId: string;
  name?: string;
  technology?: string;
  host?: string;
  port?: number;
  topic?: string;
  interval?: number;
  burst?: number;
  template?: string;
  format?: MessageFormat;
}

export interface VariableConfigPayload {
  variableId: string;
  name?: string;
  type?: string;
  scope?: VariableScope;
  groupId?: string;
  config?: Record<string, unknown>;
}

// ─────────────────────────────────────────────────────────────
// Estado inicial completo del sistema
// ─────────────────────────────────────────────────────────────

export interface InitialStatePayload {
  systemStatus: SystemStatusPayload;
  groups: GroupState[];
  variables: VariableState[];
  metrics: MetricsPayload;
  connectorCatalog: ConnectorPluginDescriptor[];
  rollbackReport?: RollbackReportPayload;
  /** Current project settings (optional for older cores). */
  settings?: ProjectSettings;
  /** Folder of the generated files on this computer (optional for older cores). */
  outputFolder?: OutputFolderInfo;
  /** Outputs of the project (optional for cores older than 0.6.2). */
  outputs?: SharedOutput[];
  /** REC state (optional for cores older than 0.7.0). */
  recording?: RecordingStatus;
  /** The recording open in replay mode, or null in the editor (optional for cores older than 0.7.0). */
  replay?: RecordingOpened | null;
  /** The replay running, or the last one (optional for cores older than 0.7.0). */
  replayStatus?: ReplayStatus;
}

export interface GroupState {
  id: string;
  name: string;
  status: 'running' | 'stopped' | 'paused';
  throughput: number;
  description: string;
  threads: number;
  outputMode: string;
  /** Missing in projects or cores older than 0.5.2: means 'flow'. */
  sequentialOrder?: string;
  /** Missing in projects or cores older than 0.6.2: means 0. */
  startDelayTicks?: number;
  enabled: boolean;
  flows: FlowState[];
}

export interface FlowState {
  id: string;
  name: string;
  technology: string;
  connectionStatus: 'connected' | 'disconnected' | 'error' | 'warning';
  throughput: number;
  latency: number;
  hasError: boolean;
  errorMessage?: string;
  interval: number;
  burst: number;
  everyTicks?: number;
  /** Event loss: percentage (0-100) of generated messages dropped at random (0 = off). */
  lossPercent?: number;
  /** Event loss: outage cycle length in ticks (integer >= 0, 0 = off). */
  outageEveryTicks?: number;
  /** Event loss: ticks lost at the end of every outage cycle (integer >= 0, 0 = off). */
  outageDurationTicks?: number;
  topic: string;
  host: string;
  port: number;
  template?: string;
  format?: MessageFormat;
  connectorConfig?: Record<string, unknown>;
  /** Output the flow sends to; missing only in projects older than 0.6.2. */
  outputId?: string | null;
  enabled: boolean;
}

export interface VariableState {
  id: string;
  name: string;
  type: 'numeric' | 'list' | 'string' | 'temporal' | 'point' | 'boolean';
  scope: VariableScope;
  flowId?: string;
  groupId?: string;
  config: Record<string, unknown>;
  description?: string;
}

// ─────────────────────────────────────────────────────────────
// Plugin Management Types
// ─────────────────────────────────────────────────────────────

export interface ValidatePluginCommandPayload {
  jarBase64: string;
  pluginName: string;
  pluginVersion: string;
}

export interface InstallPluginCommandPayload {
  jarBase64: string;
  pluginName: string;
  pluginVersion: string;
}

export interface UninstallPluginCommandPayload {
  pluginId: string;
  pluginVersion: string;
}

export interface ValidationEntry {
  level: 'INFO' | 'WARN' | 'ERROR';
  message: string;
  context?: string;
}
 
export interface PluginValidationResultPayload {
  commandId?: string;
  status: string;
  valid: boolean;
  pluginId?: string;
  displayName?: string;
  pluginVersion?: string;
  apiVersion?: string;
  description?: string;
  /** Number of configuration fields declared by the plugin. */
  fieldCount?: number;
  logs: ValidationEntry[];
}

export interface PluginInstallResultPayload {
  commandId?: string;
  status: string;
  success: boolean;
  message: string;
  restartRequired: boolean;
}

export interface RestartRequiredPayload {
  message: string;
  delaySeconds: number;
}
