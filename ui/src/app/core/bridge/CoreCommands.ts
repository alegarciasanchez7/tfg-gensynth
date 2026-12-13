import { bridge } from '../bridge';
import type { GetReplayAnalysisCommandPayload, GetReplayMessagesCommandPayload, OpenOutputFolderResponsePayload, OpenRecordingResponsePayload, ReplayAnalysisResponsePayload, ReplayMessagesResponsePayload, ReplayStatusResponsePayload, StartReplayCommandPayload, OutputFolderResponsePayload, PickRecordingFileResponsePayload, PluginValidationResultPayload, PluginInstallResultPayload, StateFileResponsePayload, UpdateCheckPayload, UpdateRecordingCommandPayload, UpdateRecordingResponsePayload } from '../types';
import type { Group, MonitorTarget, ProjectSettings, SharedOutput, Variable } from '../../types';

export const CoreCommands = {
  // System
  startSystem: () => bridge.send('START_SYSTEM'),
  stopSystem: () => bridge.send('STOP_SYSTEM'),
  pauseSystem: () => bridge.send('PAUSE_SYSTEM'),
  resumeSystem: () => bridge.send('RESUME_SYSTEM'),
  getInitialState: () => bridge.send('GET_INITIAL_STATE'),
  /** Opens the file dialog; with a path (desktop mode), loads that file without it. */
  loadState: (filePath?: string) =>
    bridge.send<'LOAD_STATE', StateFileResponsePayload>('LOAD_STATE', filePath ? { filePath } : undefined),
  saveState: () => bridge.send<'SAVE_STATE', StateFileResponsePayload>('SAVE_STATE'),

  // Groups
  startGroup: (groupId: string) => bridge.send('START_GROUP', { groupId }),
  stopGroup: (groupId: string) => bridge.send('STOP_GROUP', { groupId }),
  pauseGroup: (groupId: string) => bridge.send('PAUSE_GROUP', { groupId }),
  createGroup: (config: { name: string; threads?: number; outputMode?: string; sequentialOrder?: string; startDelayTicks?: number }) =>
    bridge.send('CREATE_GROUP', config),
  deleteGroup: (groupId: string) => bridge.send('DELETE_GROUP', { groupId }),
  updateGroup: (config: { groupId: string; name?: string; threads?: number; outputMode?: string; sequentialOrder?: string; flowIds?: string[]; startDelayTicks?: number }) =>
    bridge.send('UPDATE_GROUP_CONFIG', config),
  /** Changes the order of the groups at once; groups not listed keep their order after them. */
  reorderGroups: (groupIds: string[]) => bridge.send('REORDER_GROUPS', { groupIds }),

  // Flows
  createFlow: (config: { groupId: string; name: string; technology: string; host: string; port: number; outputId?: string | null }) =>
    bridge.send('CREATE_FLOW', config),
  deleteFlow: (flowId: string, groupId: string) => bridge.send('DELETE_FLOW', { flowId, groupId }),
  updateFlow: (config: { flowId: string; groupId: string; [key: string]: unknown }) =>
    bridge.send('UPDATE_FLOW_CONFIG', config),

  // Outputs
  createOutput: (config: { name: string; technology: string; connectorConfig?: Record<string, unknown>; outputId?: string }) =>
    bridge.send('CREATE_OUTPUT', config),
  updateOutput: (config: { outputId: string; name?: string; technology?: string; connectorConfig?: Record<string, unknown> }) =>
    bridge.send('UPDATE_OUTPUT', config),
  /** Refused with OUTPUT_IN_USE (the flows in the error details) while flows use the output. */
  deleteOutput: (outputId: string) => bridge.send('DELETE_OUTPUT', { outputId }),

  // Live monitor of an output or a flow
  subscribeOutputMonitor: (target: MonitorTarget) => bridge.send('SUBSCRIBE_OUTPUT_MONITOR', target),
  unsubscribeOutputMonitor: (target: MonitorTarget) => bridge.send('UNSUBSCRIBE_OUTPUT_MONITOR', target),
  /** Opens the file the output (or the flow's File Output) writes; the Core picks the path. */
  openOutputFile: (target: MonitorTarget) => bridge.send<'OPEN_OUTPUT_FILE', { path?: string }>('OPEN_OUTPUT_FILE', target),

  // Variables
  createVariable: (config: { name: string; type: string; scope: 'global' | 'group' | 'local'; config?: Record<string, unknown> }) =>
    bridge.send('CREATE_VARIABLE', config),
  deleteVariable: (variableId: string) => bridge.send('DELETE_VARIABLE', { variableId }),
  updateVariable: (config: { variableId: string; [key: string]: unknown }) =>
    bridge.send('UPDATE_VARIABLE', config),

  // Connector catalog
  getConnectorCatalog: () => bridge.send('GET_CONNECTOR_CATALOG'),
  getLatestConnector: (pluginId: string) => bridge.send('GET_LATEST_CONNECTOR', { pluginId }),

  // Metrics
  subscribeMetrics: () => bridge.send('SUBSCRIBE_METRICS'),
  unsubscribeMetrics: () => bridge.send('UNSUBSCRIBE_METRICS'),

  // Plugin management
  validatePlugin: (jarBase64: string, pluginName: string, pluginVersion: string): Promise<PluginValidationResultPayload> =>
    bridge.send<'VALIDATE_PLUGIN', PluginValidationResultPayload>('VALIDATE_PLUGIN', { jarBase64, pluginName, pluginVersion }),
  installPlugin: (jarBase64: string, pluginName: string, pluginVersion: string): Promise<PluginInstallResultPayload> =>
    bridge.send<'INSTALL_PLUGIN', PluginInstallResultPayload>('INSTALL_PLUGIN', { jarBase64, pluginName, pluginVersion }),
  uninstallPlugin: (pluginId: string, pluginVersion: string): Promise<PluginInstallResultPayload> =>
    bridge.send<'UNINSTALL_PLUGIN', PluginInstallResultPayload>('UNINSTALL_PLUGIN', { pluginId, pluginVersion }),

  // State management
  importState: (groups: Group[], variables: Variable[], settings?: ProjectSettings, outputs: SharedOutput[] = []) =>
    bridge.send('IMPORT_STATE', settings ? { groups, variables, settings, outputs } : { groups, variables, outputs }),
  exportState: (filePath: string) =>
    bridge.send<'EXPORT_STATE', StateFileResponsePayload>('EXPORT_STATE', { filePath }),

  // Project settings
  updateSettings: (settings: Partial<ProjectSettings>) => bridge.send('UPDATE_SETTINGS', settings),

  // Preferences of this computer
  updateOutputFolder: (path: string | null) =>
    bridge.send<'UPDATE_OUTPUT_FOLDER', OutputFolderResponsePayload>('UPDATE_OUTPUT_FOLDER', { path }),
  /** Shows the session folder (chosen by the Core) in the file explorer. */
  openOutputFolder: () => bridge.send<'OPEN_OUTPUT_FOLDER', OpenOutputFolderResponsePayload>('OPEN_OUTPUT_FOLDER'),

  // Updates: the Core builds every URL; the UI only names the version the user accepted
  checkForUpdates: () => bridge.send<'CHECK_FOR_UPDATES', UpdateCheckPayload>('CHECK_FOR_UPDATES'),
  installUpdate: (version: string) => bridge.send('INSTALL_UPDATE', { version }),
  cancelUpdate: () => bridge.send('CANCEL_UPDATE'),

  // Recording (REC)
  /** Arms REC for the next run, or turns it off (enabled: false). Refused while running. */
  updateRecording: (payload: UpdateRecordingCommandPayload) =>
    bridge.send<'UPDATE_RECORDING', UpdateRecordingResponsePayload>('UPDATE_RECORDING', payload),
  /** Shows the folder of a saved recording in the file explorer. */
  openRecordingFolder: (path: string) => bridge.send('OPEN_RECORDING_FOLDER', { path }),

  // Replay mode
  /** Opens a .gsrec in replay mode; without a path the desktop app shows its open dialog. */
  openRecording: (filePath?: string) =>
    bridge.send<'OPEN_RECORDING', OpenRecordingResponsePayload>('OPEN_RECORDING', filePath ? { filePath } : undefined),
  /** Closes the open recording: back to the editor. */
  closeRecording: () => bridge.send('CLOSE_RECORDING'),
  /** A page of the replay feed. */
  getReplayMessages: (query: GetReplayMessagesCommandPayload) =>
    bridge.send<'GET_REPLAY_MESSAGES', ReplayMessagesResponsePayload>('GET_REPLAY_MESSAGES', query),
  /** The Analysis of a range of the open recording. */
  getReplayAnalysis: (query: GetReplayAnalysisCommandPayload) =>
    bridge.send<'GET_REPLAY_ANALYSIS', ReplayAnalysisResponsePayload>('GET_REPLAY_ANALYSIS', query),
  /** Sends a range of the open recording again (RERUN). */
  startReplay: (request: StartReplayCommandPayload) =>
    bridge.send<'START_REPLAY', ReplayStatusResponsePayload>('START_REPLAY', request),
  pauseReplay: () => bridge.send<'PAUSE_REPLAY', ReplayStatusResponsePayload>('PAUSE_REPLAY'),
  resumeReplay: () => bridge.send<'RESUME_REPLAY', ReplayStatusResponsePayload>('RESUME_REPLAY'),
  stopReplay: () => bridge.send<'STOP_REPLAY', ReplayStatusResponsePayload>('STOP_REPLAY'),

  // Desktop specific
  pickDirectory: () => bridge.send('PICK_DIRECTORY'),
  /** Save dialog of the recording file; answers the chosen .gsrec path. */
  pickRecordingFile: (suggestedPath?: string) =>
    bridge.send<'PICK_RECORDING_FILE', PickRecordingFileResponsePayload>(
      'PICK_RECORDING_FILE', suggestedPath ? { suggestedPath } : undefined),
  /** Answers CLOSE_REQUESTED: true closes the window, false says the user is being asked. */
  closeWindow: (confirmed: boolean) => bridge.send('CLOSE_WINDOW', { confirmed }),

  // Cloning
  cloneGroup: (groupId: string, count: number, namingPattern?: string) => bridge.send('CLONE_GROUP', { groupId, count, namingPattern }),
  cloneFlow: (groupId: string, flowId: string, count: number, namingPattern?: string) => bridge.send('CLONE_FLOW', { groupId, flowId, count, namingPattern }),
};
