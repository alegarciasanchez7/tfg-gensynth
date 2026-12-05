/**
 * CRUD Actions for AppContext
 * 
 * Defines functions for create, update, and delete operations on:
 * - Groups
 * - Flows
 * - Variables
 * 
 * All actions include:
 * - Input validation
 * - Error handling
 * - Logging
 * - Reducer action dispatch
 */

import type React from 'react';
import bridge from '../core/bridge';
import type { Variable } from '../types';
import type { AppAction } from './reducer';
import { mapGroupFromCore } from './helpers/groupHelpers';
import type { GroupState, FlowState, VariableState } from '../core/types';
import type { OptimisticManager } from './optimisticManager';
import { randomUUID } from '../core/randomId';
import type { CreateFlowOptions, CreateVariableOptions, FlowConfigUpdate, GroupConfigUpdate, OutputConfigUpdate } from './crudTypes';
import type { SharedOutput } from '../types';

// ─────────────────────────────────────────────────────────────
// Helper Types
// ─────────────────────────────────────────────────────────────

export interface CRUDError {
  code: string;
  message: string;
  details?: Record<string, unknown>;
}

export interface CRUDActionContext {
  dispatch: React.Dispatch<AppAction>;
  reportError: (source: string, action: string, error: unknown) => void;
  connectionMode: 'websocket' | 'jcef' | 'mock';
  optimisticManager: OptimisticManager | null;
}

// ─────────────────────────────────────────────────────────────
// Utilities
// ─────────────────────────────────────────────────────────────

function throwValidationError(field: string, reason: string): never {
  throw new Error(`Validation failed: ${field} ${reason}`);
}

function generateId(): string {
  return randomUUID().replace(/-/g, '').substring(0, 9);
}

function extractCommandError(error: unknown): CRUDError {
  if (error instanceof Error) {
    const message = error.message;
    
    // Parse backend errors if they include a code
    if (message.includes('NOT_FOUND')) {
      return { code: 'NOT_FOUND', message: 'Resource not found' };
    }
    if (message.includes('INVALID_PAYLOAD')) {
      return { code: 'INVALID_PAYLOAD', message: 'Invalid data' };
    }
    if (message.includes('DUPLICATE')) {
      return { code: 'DUPLICATE', message: 'Resource already exists' };
    }
    if (message.includes('INVALID_CONNECTOR')) {
      return { code: 'INVALID_CONNECTOR', message: 'Invalid connector' };
    }
    
    return { code: 'UNKNOWN_ERROR', message };
  }
  return { code: 'UNKNOWN_ERROR', message: String(error) };
}

// ─────────────────────────────────────────────────────────────
// GROUPS: Create, Update, Delete
// ─────────────────────────────────────────────────────────────

/**
 * Create a new group
 */
export async function createGroup(
  ctx: CRUDActionContext,
  name: string,
  description?: string,
  onResponse?: (data: GroupState) => void,
): Promise<GroupState> {
  // Validations
  if (!name?.trim()) {
    throwValidationError('name', 'is required and cannot be empty');
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      const response = await bridge.send('CREATE_GROUP', {
        name: name.trim(),
        description: description?.trim() || '',
      }, onResponse);
      
      // Backend returns the created group or just confirms
      // We expect the groups-update event to fire
      if (response && typeof response === 'object' && 'id' in response) {
        return response as GroupState;
      }
    }

    // For mock mode, create locally
    const groupId = generateId();
    const newGroup: GroupState = {
      id: groupId,
      name: name.trim(),
      description: description?.trim() || '',
      status: 'stopped',
      throughput: 0,
      threads: 1,
      outputMode: 'parallel',
      sequentialOrder: 'flow',
      startDelayTicks: 0,
      enabled: true,
      flows: [],
    };

    ctx.dispatch({ type: 'SET_GROUPS', payload: [mapGroupFromCore(newGroup)] });
    return newGroup;
  } catch (error) {
    const err = extractCommandError(error);
    ctx.reportError('GROUPS', `createGroup(${name})`, error);
    throw err;
  }
}

/**
 * Sends the new order of a group's flows. The flows not listed keep their order after them.
 */
export async function reorderGroupFlows(
  ctx: CRUDActionContext,
  groupId: string,
  flowIds: string[],
): Promise<void> {
  if (!groupId?.trim()) {
    throwValidationError('groupId', 'is required');
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('UPDATE_GROUP_CONFIG', { groupId: groupId.trim(), flowIds });
    }
  } catch (error) {
    ctx.reportError('GROUPS', `reorderGroupFlows(${groupId})`, error);
    throw extractCommandError(error);
  }
}

/**
 * Sends the new order of the groups. The groups not listed keep their order after them.
 */
export async function reorderGroups(ctx: CRUDActionContext, groupIds: string[]): Promise<void> {
  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('REORDER_GROUPS', { groupIds });
    }
  } catch (error) {
    ctx.reportError('GROUPS', 'reorderGroups', error);
    throw extractCommandError(error);
  }
}

/**
 * Update group configuration
 */
export async function updateGroupConfig(
  ctx: CRUDActionContext,
  groupId: string,
  config: GroupConfigUpdate,
  groupName?: string,
): Promise<void> {
  if (!groupId?.trim()) {
    throwValidationError('groupId', 'is required');
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('UPDATE_GROUP_CONFIG', {
        groupId: groupId.trim(),
        ...config,
      });
    }

    ctx.dispatch({
      type: 'UPDATE_GROUP',
      payload: { id: groupId, ...config },
    });

    if (config.enabled !== undefined) {
      ctx.dispatch({
        type: 'ADD_LOG',
        payload: {
          id: `group_enabled_${Date.now()}`,
          timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
          level: 'info',
          source: 'GROUPS',
          message: `Group '${groupName || groupId}' ${config.enabled ? 'unblocked' : 'blocked'}`,
        },
      });
    }
  } catch (error) {
    ctx.reportError('GROUPS', `updateGroupConfig(${groupId})`, error);
    throw extractCommandError(error);
  }
}

/**
 * Delete a group
 */
export async function deleteGroup(
  ctx: CRUDActionContext,
  groupId: string,
): Promise<void> {
  if (!groupId?.trim()) {
    throwValidationError('groupId', 'is required');
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('DELETE_GROUP', {
        groupId: groupId.trim(),
      });
    }

    // Local state reconciliation is handled by AppContext.
  } catch (error) {
    ctx.reportError('GROUPS', `deleteGroup(${groupId})`, error);
    throw extractCommandError(error);
  }
}

// ─────────────────────────────────────────────────────────────
// FLOWS: Create, Update, Delete
// ─────────────────────────────────────────────────────────────

/**
 * Create a new flow within a group
 */
export async function createFlow(
  ctx: CRUDActionContext,
  groupId: string,
  options: CreateFlowOptions,
  onResponse?: (data: FlowState) => void,
): Promise<FlowState> {
  const { name, technology, host, port, topic, interval, burst, template, connectorConfig, everyTicks, autoRename, outputId } = options;
  // Validations
  if (!groupId?.trim()) throwValidationError('groupId', 'is required');
  if (!name?.trim()) throwValidationError('name', 'is required');
  if (!technology?.trim()) throwValidationError('technology', 'is required');
  // host/port/topic are legacy: the destination is part of the connector configuration

  try {
    if (ctx.connectionMode !== 'mock') {
      const response = await bridge.send('CREATE_FLOW', {
        groupId: groupId.trim(),
        name: name.trim(),
        technology: technology.trim(),
        host: host?.trim() ?? '',
        port,
        topic: topic?.trim() || '',
        interval: interval ?? 1000,
        burst: burst ?? 1,
        everyTicks: everyTicks ?? 1,
        template: template || '{}',
        ...(connectorConfig && { connectorConfig }),
        ...(autoRename && { autoRename: true }),
        ...(outputId && { outputId }),
      }, onResponse);

      if (response && typeof response === 'object' && 'id' in response) {
        return response as FlowState;
      }
    }

    // For mock mode
    const flowId = generateId();
    const newFlow: FlowState = {
      id: flowId,
      name: name.trim(),
      technology: technology.trim(),
      connectionStatus: 'disconnected',
      throughput: 0,
      latency: 0,
      hasError: false,
      errorMessage: undefined,
      interval: interval ?? 1000,
      burst: burst ?? 1,
      everyTicks: everyTicks ?? 1,
      topic: topic?.trim() || '',
      host: host?.trim() ?? '',
      port,
      enabled: true,
    };

    return newFlow;
  } catch (error) {
    ctx.reportError('FLOWS', `createFlow(${name})`, error);
    throw extractCommandError(error);
  }
}

/**
 * Update flow configuration
 */
export async function updateFlowConfig(
  ctx: CRUDActionContext,
  groupId: string,
  flowId: string,
  config: FlowConfigUpdate,
  flowName?: string,
): Promise<void> {
  if (!groupId?.trim()) throwValidationError('groupId', 'is required');
  if (!flowId?.trim()) throwValidationError('flowId', 'is required');

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('UPDATE_FLOW_CONFIG', {
        groupId: groupId.trim(),
        flowId: flowId.trim(),
        ...config,
      });
    }

    // Wait for groups-update event to update
    ctx.dispatch({
      type: 'ADD_LOG',
      payload: {
        id: `flow_update_${Date.now()}`,
        timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
        // Sent on every keystroke of the flow editors: debug, so it does not flood the log
        level: 'debug',
        source: 'FLOWS',
        message: `Flow '${flowName || flowId}' configuration updated`,
      },
    });

    if (config.enabled !== undefined) {
      ctx.dispatch({
        type: 'ADD_LOG',
        payload: {
          id: `flow_enabled_${Date.now()}`,
          timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
          level: 'info',
          source: 'FLOWS',
          message: `Flow '${flowName || flowId}' ${config.enabled ? 'unblocked' : 'blocked'}`,
        },
      });
    }
  } catch (error) {
    ctx.reportError('FLOWS', `updateFlowConfig(${flowId})`, error);
    throw extractCommandError(error);
  }
}

/**
 * Delete a flow
 */
export async function deleteFlow(
  ctx: CRUDActionContext,
  groupId: string,
  flowId: string,
  flowName?: string,
): Promise<void> {
  if (!groupId?.trim()) throwValidationError('groupId', 'is required');
  if (!flowId?.trim()) throwValidationError('flowId', 'is required');

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('DELETE_FLOW', {
        groupId: groupId.trim(),
        flowId: flowId.trim(),
      });
    }

    ctx.dispatch({
      type: 'ADD_LOG',
      payload: {
        id: `flow_delete_${Date.now()}`,
        timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
        level: 'info',
        source: 'FLOWS',
        message: `Flow '${flowName || flowId}' deleted`,
      },
    });
  } catch (error) {
    ctx.reportError('FLOWS', `deleteFlow(${flowId})`, error);
    throw extractCommandError(error);
  }
}

// ─────────────────────────────────────────────────────────────
// VARIABLES: Create, Update, Delete
// ─────────────────────────────────────────────────────────────

/**
 * Create a new system variable
 */
export async function createVariable(
  ctx: CRUDActionContext,
  options: CreateVariableOptions,
  onResponse?: (data: VariableState) => void,
): Promise<VariableState> {
  const { name, type, scope, config, flowId, groupId, variableId } = options;
  // Validations
  if (!name?.trim()) throwValidationError('name', 'is required');
  const validTypes = ['numeric', 'string', 'boolean', 'temporal', 'point', 'list'];
  if (!validTypes.includes(type)) {
    throwValidationError('type', `must be one of: ${validTypes.join(', ')}`);
  }
  const validScopes = ['global', 'group', 'local'];
  if (!validScopes.includes(scope)) {
    throwValidationError('scope', `must be one of: ${validScopes.join(', ')}`);
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      const response = await bridge.send('CREATE_VARIABLE', {
        name: name.trim(),
        type,
        scope,
        config: config || {},
        flowId,
        groupId,
        variableId,
      }, onResponse);
      if (response && typeof response === 'object' && 'id' in response) {
        return response as VariableState;
      }
    }

    const generatedId = variableId ?? generateId();
    const newVariable: VariableState = {
      id: generatedId,
      name: name.trim(),
      type,
      scope,
      flowId,
      groupId,
      config: config || {},
    };

    return newVariable;
  } catch (error) {
    ctx.reportError('VARIABLES', `createVariable(${name})`, error);
    throw extractCommandError(error);
  }
}

/**
 * Update an existing variable
 */
export async function updateVariable(
  ctx: CRUDActionContext,
  variableId: string,
  updates: Partial<Omit<Variable, 'id'>>,
  variableName?: string,
): Promise<void> {
  if (!variableId?.trim()) {
    throwValidationError('variableId', 'is required');
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('UPDATE_VARIABLE', {
        variableId: variableId.trim(),
        ...updates,
      });
    }

    // Wait for variables update event
    ctx.dispatch({
      type: 'ADD_LOG',
      payload: {
        id: `var_update_${Date.now()}`,
        timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
        level: 'info',
        source: 'VARIABLES',
        message: `Variable '${variableName || variableId}' updated`,
      },
    });
  } catch (error) {
    ctx.reportError('VARIABLES', `updateVariable(${variableId})`, error);
    throw extractCommandError(error);
  }
}

/**
 * Delete a variable
 */
export async function deleteVariable(
  ctx: CRUDActionContext,
  variableId: string,
  variableName?: string,
): Promise<void> {
  if (!variableId?.trim()) {
    throwValidationError('variableId', 'is required');
  }

  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('DELETE_VARIABLE', {
        variableId: variableId.trim(),
      });
    }

    ctx.dispatch({
      type: 'ADD_LOG',
      payload: {
        id: `var_delete_${Date.now()}`,
        timestamp: new Date().toLocaleTimeString('en-GB', { hour12: false }),
        level: 'info',
        source: 'VARIABLES',
        message: `Variable '${variableName || variableId}' deleted`,
      },
    });
  } catch (error) {
    ctx.reportError('VARIABLES', `deleteVariable(${variableId})`, error);
    throw extractCommandError(error);
  }
}

// ─────────────────────────────────────────────────────────────
// SHARED OUTPUTS: Create, Update, Delete
// ─────────────────────────────────────────────────────────────

/**
 * Creates a shared output with the id chosen by the UI, so the optimistic copy needs no
 * reconciliation. The Core answers with OUTPUTS_UPDATE.
 */
export async function createOutput(ctx: CRUDActionContext, output: SharedOutput): Promise<void> {
  if (!output.name?.trim()) throwValidationError('name', 'is required and cannot be empty');
  if (!output.technology?.trim()) throwValidationError('technology', 'is required');
  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('CREATE_OUTPUT', {
        outputId: output.id,
        name: output.name.trim(),
        technology: output.technology,
        connectorConfig: output.connectorConfig,
      });
    }
  } catch (error) {
    ctx.reportError('OUTPUTS', `createOutput(${output.name})`, error);
    throw error;
  }
}

/** Changes a shared output; its connection settings apply the next time its flows start. */
export async function updateOutput(ctx: CRUDActionContext, outputId: string, changes: OutputConfigUpdate): Promise<void> {
  if (!outputId?.trim()) throwValidationError('outputId', 'is required');
  if (changes.name !== undefined && !changes.name.trim()) throwValidationError('name', 'cannot be empty');
  try {
    if (ctx.connectionMode !== 'mock') {
      await bridge.send('UPDATE_OUTPUT', { outputId, ...changes, ...(changes.name !== undefined && { name: changes.name.trim() }) });
    }
  } catch (error) {
    ctx.reportError('OUTPUTS', `updateOutput(${outputId})`, error);
    throw error;
  }
}

/**
 * Deletes a shared output. The Core refuses it with OUTPUT_IN_USE while flows send to it; the
 * error keeps its code and details (the flows) for the caller.
 */
export async function deleteOutput(ctx: CRUDActionContext, outputId: string): Promise<void> {
  if (!outputId?.trim()) throwValidationError('outputId', 'is required');
  if (ctx.connectionMode !== 'mock') {
    await bridge.send('DELETE_OUTPUT', { outputId });
  }
}
