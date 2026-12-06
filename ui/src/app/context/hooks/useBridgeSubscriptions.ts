import { useEffect, useRef } from 'react';
import bridge, { CoreCommands } from '../../core/bridge';
import type {
  SystemStatusPayload,
  MetricsPayload,
  LogPayload,
  GroupState,
  VariableState,
  FlowMetricsPayload,
  InitialStatePayload,
  TracePayload,
  UpdateStatusPayload,
} from '../../core/types';
import type { Variable, ProjectSettings, RecordingOpened, RecordingSaved, RecordingStatus, ReplayStatus, SharedOutput } from '../../types';
import { normalizeOutputsFromSnapshot } from '../../core/fileStorage';
import { normalizeProjectSettings } from '../../core/tickSettings';
import type { AppState, AppAction } from '../reducer';
import { mapGroupsFromCore } from '../helpers/groupHelpers';
import { formatConnectorHealthMessage } from '../helpers/connectorHelpers';
import {
  normalizeVariableFromCore,
  normalizeVariableListFromCore,
  withChangedVariable,
  type RawVariable,
} from '../variableNormalization';
import { reconcileState, applyReconciliation, logReconciliationResults } from '../reconciliationHelper';
import type { OptimisticManager } from '../optimisticManager';

interface UseBridgeSubscriptionsProps {
  state: AppState;
  stateRef: React.RefObject<AppState>;
  dispatch: React.Dispatch<AppAction>;
  optimisticManager: OptimisticManager | null;
  useMockData?: boolean;
}

export function useBridgeSubscriptions({
  state,
  stateRef,
  dispatch,
  optimisticManager,
  useMockData = false,
}: UseBridgeSubscriptionsProps) {
  const connectionAttempted = useRef(false);
  const lastConnectorHealthSignature = useRef('');
  /** The last list of variables the Core sent; a VARIABLE_CHANGED only patches it. */
  const serverVariablesRef = useRef<Variable[] | null>(null);

  // Initial connection to the Core
  useEffect(() => {
    if (connectionAttempted.current) return;
    connectionAttempted.current = true;

    const initConnection = async () => {
      if (useMockData) {
        return;
      }

      try {
        await bridge.connect();
        dispatch({ 
          type: 'SET_CONNECTED', 
          payload: { connected: true, mode: bridge.getMode() } 
        });

        await CoreCommands.getInitialState();
        await CoreCommands.subscribeMetrics();
      } catch (error) {
        console.error('[AppContext] Error connecting to the Core:', error);
        dispatch({ type: 'SET_CONNECTED', payload: { connected: false, mode: 'websocket' } });
      }
    };

    void initConnection();
  }, [useMockData, dispatch]);

  // Health logging
  useEffect(() => {
    const signature = state.connectorHealthSummary
      .map((entry) => `${entry.pluginId}@${entry.pluginVersion}:${entry.status}:${entry.flowCount}:${entry.connectedCount}:${entry.warningCount}:${entry.errorCount}`)
      .join('|');

    if (!signature || signature === lastConnectorHealthSignature.current) {
      return;
    }

    lastConnectorHealthSignature.current = signature;

    const overallStatus = state.connectorHealthSummary.some((entry) => entry.status === 'degraded') ? 'warn' : 'info';
    dispatch({
      type: 'ADD_LOG',
      payload: {
        id: `health_${Date.now()}`,
        timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
        level: overallStatus,
        source: 'CONNECTORS',
        message: formatConnectorHealthMessage(state.connectorHealthSummary),
      },
    });
  }, [state.connectorHealthSummary, dispatch]);

  // Subscribers for Core events
  useEffect(() => {
    if (useMockData) return;

    /**
     * Reconciles the local variables (and their pending operations) with the Core's list, as
     * the initial state does: confirmed operations are removed and expired ones marked failed.
     */
    const reconcileVariables = (serverVariables: Variable[]) => {
      const reconciliation = reconcileState({
        optimisticManager,
        localState: { groups: stateRef.current.groups, variables: stateRef.current.variables },
        serverState: { groups: stateRef.current.groups, variables: serverVariables },
      });
      applyReconciliation(reconciliation, optimisticManager);

      dispatch({ type: 'SET_VARIABLES', payload: reconciliation.variablesToUpdate });
    };

    const unsubscribers = [
      bridge.on('system-status', (status: SystemStatusPayload) => {
        dispatch({ type: 'SET_SYSTEM_STATUS', payload: status.status });
        if (status.sessionOutputDir !== undefined) {
          dispatch({ type: 'SET_SESSION_OUTPUT_DIR', payload: status.sessionOutputDir });
        }
      }),
      
      bridge.on('metrics', (metrics: MetricsPayload) => {
        dispatch({ type: 'SET_METRICS', payload: metrics });
      }),

      bridge.on('initial-state', (snapshot: InitialStatePayload) => {
        const currentState = stateRef.current;
        const serverGroups = mapGroupsFromCore(snapshot.groups, currentState.groups);
        const serverVariables = normalizeVariableListFromCore(snapshot.variables);
        serverVariablesRef.current = serverVariables;

        const reconciliation = reconcileState({
          optimisticManager,
          localState: {
            groups: currentState.groups,
            variables: currentState.variables,
          },
          serverState: {
            groups: serverGroups,
            variables: serverVariables,
          },
        });

        applyReconciliation(reconciliation, optimisticManager);

        if (reconciliation.operationsResolved.length > 0 || reconciliation.conflicts.length > 0) {
          const reconciliationLog = logReconciliationResults(reconciliation);
          dispatch({
            type: 'ADD_LOG',
            payload: {
              id: `reconciliation_${Date.now()}`,
              timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
              level: reconciliation.conflicts.length > 0 ? 'warn' : 'info',
              source: 'RECONCILIATION',
              message: reconciliationLog,
            },
          });
        }

        dispatch({
          type: 'LOAD_INITIAL_STATE',
          payload: {
            groups: serverGroups,
            variables: serverVariables,
            settings: snapshot.settings ? normalizeProjectSettings(snapshot.settings) : undefined,
            outputs: snapshot.outputs ? normalizeOutputsFromSnapshot(snapshot.outputs) : undefined,
            outputFolder: snapshot.outputFolder,
            connectorCatalog: snapshot.connectorCatalog,
            metrics: snapshot.metrics,
            systemStatus: snapshot.systemStatus.status,
            sessionOutputDir: snapshot.systemStatus.sessionOutputDir,
            rollbackReport: snapshot.rollbackReport,
          },
        });
        if (snapshot.recording) {
          dispatch({ type: 'SET_RECORDING', payload: snapshot.recording });
        }
        // A reloaded window goes back to the recording open in replay mode (older cores send nothing)
        if (snapshot.replay !== undefined) {
          dispatch({ type: 'SET_REPLAY', payload: snapshot.replay });
        }
        if (snapshot.replayStatus) {
          dispatch({ type: 'SET_REPLAY_STATUS', payload: snapshot.replayStatus });
        }
      }),

      bridge.on('recording-status', (recording: RecordingStatus) => {
        dispatch({ type: 'SET_RECORDING', payload: recording });
      }),

      bridge.on('recording-saved', (saved: RecordingSaved) => {
        dispatch({ type: 'SET_LAST_RECORDING', payload: saved });
      }),

      bridge.on('recording-opened', (opened: RecordingOpened) => {
        dispatch({ type: 'SET_REPLAY', payload: opened });
      }),

      bridge.on('recording-closed', () => {
        dispatch({ type: 'SET_REPLAY', payload: null });
      }),

      bridge.on('replay-status', (status: ReplayStatus) => {
        dispatch({ type: 'SET_REPLAY_STATUS', payload: status });
      }),
      
      bridge.on('log', (log: LogPayload) => {
        let formattedTime = log.timestamp;
        const date = new Date(log.timestamp);
        if (!Number.isNaN(date.getTime())) {
          formattedTime = date.toLocaleTimeString('en-GB', { hour12: false });
        }
        dispatch({ type: 'ADD_LOG', payload: { ...log, timestamp: formattedTime } });
      }),

      bridge.on('trace', (trace: TracePayload) => {
        const duration = trace.durationMs ? `(${trace.durationMs}ms)` : '';
        dispatch({
          type: 'ADD_LOG',
          payload: {
            id: `trace_${trace.commandId}_${trace.type}`,
            timestamp: new Date(trace.timestamp).toLocaleTimeString('en-GB', { hour12: false }),
            level: trace.status === 'error' ? 'error' : 'debug',
            source: 'TRACE',
            message: `[${trace.type}] ${trace.operation} ${duration}`,
            commandId: trace.commandId,
          },
        });
      }),
      
      bridge.on('groups-update', (groups: GroupState[]) => {
        const serverGroups = mapGroupsFromCore(groups, stateRef.current.groups);
        const reconciliation = reconcileState({
          optimisticManager,
          localState: { groups: stateRef.current.groups, variables: stateRef.current.variables },
          serverState: { groups: serverGroups, variables: stateRef.current.variables },
        });

        if (optimisticManager) {
          reconciliation.operationsResolved.forEach(op => {
            if (op.success) {
              optimisticManager.remove(op.commandId);
            }
          });
        }

        dispatch({ type: 'SET_GROUPS', payload: reconciliation.groupsToUpdate });
      }),

      bridge.on('variables-update', (variables: VariableState[]) => {
        const serverVariables = normalizeVariableListFromCore(variables as unknown as Variable[]);
        serverVariablesRef.current = serverVariables;
        reconcileVariables(serverVariables);
      }),

      // UPDATE_VARIABLE: the Core sends only the variable that changed, applied to its last list
      bridge.on('variable-changed', (variable: VariableState) => {
        const changed = normalizeVariableFromCore(variable as unknown as RawVariable);
        const serverVariables = withChangedVariable(serverVariablesRef.current ?? stateRef.current.variables, changed);
        serverVariablesRef.current = serverVariables;
        reconcileVariables(serverVariables);
      }),
      
      bridge.on('settings-update', (settings: ProjectSettings) => {
        dispatch({ type: 'SET_SETTINGS', payload: normalizeProjectSettings(settings) });
      }),

      bridge.on('outputs-update', (outputs: SharedOutput[]) => {
        dispatch({ type: 'SET_OUTPUTS', payload: normalizeOutputsFromSnapshot(outputs) });
      }),

      bridge.on('update-status', (status: UpdateStatusPayload) => {
        dispatch({ type: 'SET_UPDATE_STATUS', payload: status });
      }),

      bridge.on('flows-metrics', (flowsMetrics: FlowMetricsPayload[]) => {
        dispatch({ type: 'SET_FLOWS_METRICS', payload: flowsMetrics });
      }),

      bridge.on('error', ({ error, commandId, code, details, recoverable }) => {
        dispatch({
          type: 'ADD_LOG',
          payload: {
            id: `bridge_error_${Date.now()}`,
            timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
            level: recoverable ? 'warn' : 'error',
            source: 'BRIDGE',
            message: `${code ?? 'BRIDGE_ERROR'}: ${error.message}`,
            commandId,
          },
        });
        if (details && Object.keys(details).length > 0) {
          dispatch({
            type: 'ADD_LOG',
            payload: {
              id: `bridge_error_details_${Date.now()}`,
              timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
              level: 'debug',
              source: 'BRIDGE',
              message: JSON.stringify(details),
            },
          });
        }
      }),
      
      bridge.on('disconnected', () => {
        dispatch({ type: 'SET_CONNECTED', payload: { connected: false, mode: 'mock' } });
      }),
      
      bridge.on('connected', () => {
        const currentState = stateRef.current;
        dispatch({ type: 'SET_CONNECTED', payload: { connected: true, mode: bridge.getMode() } });
        
        if (currentState.isRestarting) {
          console.log('[AppContext] Reconnected after restart. Reloading UI...');
          window.location.reload();
        }
      }),

      bridge.on('restart-required', () => {
        dispatch({ type: 'SET_RESTARTING', payload: true });
      }),
    ];

    return () => {
      unsubscribers.forEach(unsub => unsub());
    };
  }, [useMockData, dispatch, stateRef, optimisticManager]);
}
