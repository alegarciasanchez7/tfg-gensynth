import type { UICommandType, UICommandPayloadMap } from '../types';
import { SUPPORTED_COMMANDS } from './BridgeTypes';

/** Reads the fields of a command payload; every field is undefined when the payload is not an object. */
type FieldReader = (field: string) => unknown;

/** Validates the payload of one command type; returns the error, or null when the payload is valid. */
type PayloadValidator = (read: FieldReader, type: UICommandType) => Error | null;

/** Whether a value is a plain object (not null, not an array). */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** A reader of the fields of a value, which reads nothing when the value is not a plain object. */
function fieldReader(value: unknown): FieldReader {
  return (field) => (isPlainObject(value) ? value[field] : undefined);
}

/** Whether every field is a string. */
function hasStrings(read: FieldReader, fields: string[]): boolean {
  return fields.every(field => typeof read(field) === 'string');
}

/** The error unless the field is a non-blank string. */
function requireStringField(read: FieldReader, field: string, message: string): Error | null {
  const value = read(field);
  return typeof value === 'string' && value.trim().length > 0 ? null : new Error(message);
}

/** The error unless every field is a string. */
function requireStrings(read: FieldReader, fields: string[], message: string): Error | null {
  return hasStrings(read, fields) ? null : new Error(message);
}

/** everyTicks (optional): an integer >= 1. */
function validateEveryTicks(read: FieldReader): Error | null {
  const everyTicks = read('everyTicks');
  return everyTicks !== undefined && !(Number.isInteger(everyTicks) && (everyTicks as number) >= 1)
    ? new Error('everyTicks must be an integer >= 1')
    : null;
}

/** Event loss fields (optional): a percentage in [0, 100] and two tick counts >= 0. */
function validateEventLoss(read: FieldReader): Error | null {
  const lossPercent = read('lossPercent');
  if (lossPercent !== undefined
    && !(typeof lossPercent === 'number' && Number.isFinite(lossPercent) && lossPercent >= 0 && lossPercent <= 100)) {
    return new Error('lossPercent must be a number between 0 and 100');
  }
  for (const field of ['outageEveryTicks', 'outageDurationTicks']) {
    const value = read(field);
    if (value !== undefined && !(Number.isInteger(value) && (value as number) >= 0)) {
      return new Error(`${field} must be an integer >= 0`);
    }
  }
  return null;
}

/** Sequential order (optional): one of the values the Core accepts. */
function validateSequentialOrder(read: FieldReader): Error | null {
  const sequentialOrder = read('sequentialOrder');
  return sequentialOrder !== undefined
    && !(sequentialOrder === 'flow' || sequentialOrder === 'random' || sequentialOrder === 'generated')
    ? new Error("sequentialOrder must be 'flow', 'random' or 'generated'")
    : null;
}

/** Start delay of a group (optional): an integer >= 0. */
function validateStartDelay(read: FieldReader): Error | null {
  const delay = read('startDelayTicks');
  return delay !== undefined && !(Number.isInteger(delay) && (delay as number) >= 0)
    ? new Error('startDelayTicks must be an integer >= 0')
    : null;
}

/** A list of ids, as in flowIds and groupIds. */
function isIdList(value: unknown): boolean {
  return Array.isArray(value) && value.every(id => typeof id === 'string');
}

/** Output of a flow (optional): an id. The Core refuses null in UPDATE_FLOW_CONFIG: a flow always has one. */
function validateOutputId(read: FieldReader): Error | null {
  const outputId = read('outputId');
  return outputId === undefined || outputId === null || typeof outputId === 'string'
    ? null
    : new Error('outputId must be an output id or null');
}

/** The tick timing and output fields shared by CREATE_FLOW and UPDATE_FLOW_CONFIG. */
function validateFlowTiming(read: FieldReader): Error | null {
  return validateEveryTicks(read) ?? validateEventLoss(read) ?? validateOutputId(read);
}

/** connectorConfig (optional): an object. */
function validateConnectorConfig(read: FieldReader): Error | null {
  const config = read('connectorConfig');
  return config === undefined || isPlainObject(config) ? null : new Error('connectorConfig must be an object');
}

/** The target of the live monitor: outputId or flowId. */
function validateMonitorTarget(read: FieldReader, type: UICommandType): Error | null {
  const outputId = read('outputId');
  const flowId = read('flowId');
  return (typeof outputId === 'string' && outputId.trim()) || (typeof flowId === 'string' && flowId.trim())
    ? null
    : new Error(`El comando ${type} requiere outputId o flowId`);
}

const noPayload: PayloadValidator = () => null;

const RECORDING_RESULTS: ReadonlySet<unknown> = new Set(['sent', 'failed', 'dropped']);

/** UPDATE_RECORDING: enabled; to arm, a path and a non-empty list of known results. */
const validateUpdateRecording: PayloadValidator = (read) => {
  const enabled = read('enabled');
  if (typeof enabled !== 'boolean') {
    return new Error('El comando UPDATE_RECORDING requiere enabled (boolean)');
  }
  if (!enabled) return null;
  const results = read('results');
  if (results !== undefined
    && !(Array.isArray(results) && results.length > 0 && results.every((r) => RECORDING_RESULTS.has(r)))) {
    return new Error('results must list sent, failed or dropped');
  }
  return requireStringField(read, 'path', 'El comando UPDATE_RECORDING requiere path para grabar');
};

/** OPEN_RECORDING: an optional path (without it, the desktop app shows its open dialog). */
const validateOpenRecording: PayloadValidator = (read) => {
  const filePath = read('filePath');
  return filePath === undefined || (typeof filePath === 'string' && filePath.trim().length > 0)
    ? null
    : new Error('filePath must be the path of a .gsrec file');
};

/** GET_REPLAY_MESSAGES: a row offset >= 0, a limit of 1..500 and optional filters. */
const validateGetReplayMessages: PayloadValidator = (read) => {
  const offset = read('offset');
  const limit = read('limit');
  if (!(Number.isInteger(offset) && (offset as number) >= 0)) {
    return new Error('offset must be an integer >= 0');
  }
  if (!(Number.isInteger(limit) && (limit as number) >= 1 && (limit as number) <= 500)) {
    return new Error('limit must be an integer between 1 and 500');
  }
  const flows = read('flows');
  if (flows !== undefined && !isIdList(flows)) {
    return new Error('flows must be a list of flow ids');
  }
  const results = read('results');
  if (results !== undefined && !(Array.isArray(results) && results.every((r) => RECORDING_RESULTS.has(r)))) {
    return new Error('results must list sent, failed or dropped');
  }
  const text = read('text');
  return text === undefined || typeof text === 'string' ? null : new Error('text must be a string');
};

/** GET_REPLAY_ANALYSIS: an optional range from message 1 and optional flows. */
const validateGetReplayAnalysis: PayloadValidator = (read) => {
  const fromN = read('fromN') ?? 1;
  const toN = read('toN');
  if (!(Number.isInteger(fromN) && (fromN as number) >= 1)) return new Error('fromN must be a whole number from 1');
  if (toN !== undefined && !(Number.isInteger(toN) && (toN as number) >= (fromN as number))) {
    return new Error('toN must be a whole number, with toN >= fromN');
  }
  const flows = read('flows');
  return flows === undefined || isIdList(flows) ? null : new Error('flows must list flow ids');
};

/** START_REPLAY: a range from message 1, a known speed with its value, the passes and the outputs. */
const validateStartReplay: PayloadValidator = (read) => {
  const fromN = read('fromN');
  const toN = read('toN');
  if (!(Number.isInteger(fromN) && (fromN as number) >= 1 && Number.isInteger(toN) && (toN as number) >= (fromN as number))) {
    return new Error('fromN and toN must be whole numbers, from 1, with toN >= fromN');
  }
  const flows = read('flows');
  const results = read('results');
  if (!isIdList(flows) || !(Array.isArray(results) && results.every((r) => RECORDING_RESULTS.has(r)))) {
    return new Error('flows must list flow ids and results sent, failed or dropped');
  }
  const speed = read('speed');
  const positive = (value: unknown) => typeof value === 'number' && Number.isFinite(value) && value > 0;
  if (!(speed === 'max' || (speed === 'pace' && positive(read('factor'))) || (speed === 'rate' && positive(read('rate'))))) {
    return new Error("speed must be 'max', 'pace' with a factor > 0 or 'rate' with a rate > 0");
  }
  const passes = read('passes');
  if (!(passes === null || (Number.isInteger(passes) && (passes as number) >= 1))) {
    return new Error('passes must be a whole number from 1, or null to repeat until stopped');
  }
  const outputs = read('outputs');
  return typeof outputs === 'object' && outputs !== null && !Array.isArray(outputs)
    ? null
    : new Error('outputs must map output ids to their settings');
};

const requireGroupId: PayloadValidator = (read, type) =>
  requireStringField(read, 'groupId', `El comando ${type} requiere groupId`);

const validatePluginJar: PayloadValidator = (read, type) =>
  requireStrings(read, ['jarBase64', 'pluginName', 'pluginVersion'],
    `El comando ${type} requiere jarBase64, pluginName y pluginVersion`);

/** The validator of every supported command. */
const VALIDATORS: Partial<Record<UICommandType, PayloadValidator>> = {
  START_SYSTEM: noPayload,
  STOP_SYSTEM: noPayload,
  PAUSE_SYSTEM: noPayload,
  RESUME_SYSTEM: noPayload,
  GET_INITIAL_STATE: noPayload,
  LOAD_STATE: noPayload,
  SAVE_STATE: noPayload,
  GET_CONNECTOR_CATALOG: noPayload,
  SUBSCRIBE_METRICS: noPayload,
  UNSUBSCRIBE_METRICS: noPayload,
  CHECK_FOR_UPDATES: noPayload,
  CANCEL_UPDATE: noPayload,
  OPEN_OUTPUT_FOLDER: noPayload,
  PICK_DIRECTORY: noPayload,
  PICK_RECORDING_FILE: noPayload,
  EXPORT_STATE: noPayload,
  UPDATE_RECORDING: validateUpdateRecording,
  OPEN_RECORDING_FOLDER: (read) =>
    requireStringField(read, 'path', 'El comando OPEN_RECORDING_FOLDER requiere path'),
  OPEN_RECORDING: validateOpenRecording,
  CLOSE_RECORDING: noPayload,
  GET_REPLAY_MESSAGES: validateGetReplayMessages,
  GET_REPLAY_ANALYSIS: validateGetReplayAnalysis,
  START_REPLAY: validateStartReplay,
  PAUSE_REPLAY: noPayload,
  RESUME_REPLAY: noPayload,
  STOP_REPLAY: noPayload,
  START_GROUP: requireGroupId,
  STOP_GROUP: requireGroupId,
  PAUSE_GROUP: requireGroupId,
  DELETE_GROUP: requireGroupId,
  DELETE_VARIABLE: (read) =>
    requireStringField(read, 'variableId', 'El comando DELETE_VARIABLE requiere variableId'),
  GET_LATEST_CONNECTOR: (read) =>
    requireStringField(read, 'pluginId', 'El comando GET_LATEST_CONNECTOR requiere pluginId'),
  DELETE_FLOW: (read) =>
    requireStrings(read, ['flowId', 'groupId'], 'El comando DELETE_FLOW requiere flowId y groupId'),
  CREATE_GROUP: (read) =>
    validateSequentialOrder(read) ?? validateStartDelay(read)
    ?? requireStringField(read, 'name', 'El comando CREATE_GROUP requiere name'),
  CREATE_FLOW: (read) =>
    validateFlowTiming(read)
    ?? requireStrings(read, ['groupId', 'name', 'technology'], 'El comando CREATE_FLOW requiere groupId, name y technology'),
  UPDATE_GROUP_CONFIG: (read) => {
    const fieldError = validateSequentialOrder(read) ?? validateStartDelay(read);
    if (fieldError) return fieldError;
    const flowIds = read('flowIds');
    if (flowIds !== undefined && !isIdList(flowIds)) {
      return new Error('flowIds must be a list of flow ids');
    }
    return requireStringField(read, 'groupId', 'El comando UPDATE_GROUP_CONFIG requiere groupId');
  },
  REORDER_GROUPS: (read) =>
    isIdList(read('groupIds')) ? null : new Error('El comando REORDER_GROUPS requiere groupIds (lista de ids)'),
  UPDATE_FLOW_CONFIG: (read) =>
    validateFlowTiming(read)
    ?? requireStrings(read, ['flowId', 'groupId'], 'El comando UPDATE_FLOW_CONFIG requiere flowId y groupId'),
  CREATE_VARIABLE: (read) =>
    requireStrings(read, ['name', 'type', 'scope'], 'El comando CREATE_VARIABLE requiere name, type y scope'),
  UPDATE_VARIABLE: (read) =>
    requireStringField(read, 'variableId', 'El comando UPDATE_VARIABLE requiere variableId'),
  VALIDATE_PLUGIN: validatePluginJar,
  INSTALL_PLUGIN: validatePluginJar,
  UNINSTALL_PLUGIN: (read) =>
    requireStrings(read, ['pluginId', 'pluginVersion'], 'El comando UNINSTALL_PLUGIN requiere pluginId y pluginVersion'),
  IMPORT_STATE: (read) =>
    Array.isArray(read('groups')) && Array.isArray(read('variables'))
      ? null
      : new Error('El comando IMPORT_STATE requiere un payload con groups y variables (arrays)'),
  CLONE_GROUP: (read) =>
    requireStringField(read, 'groupId', 'El comando CLONE_GROUP requiere groupId'),
  CLONE_FLOW: (read) =>
    requireStrings(read, ['groupId', 'flowId'], 'El comando CLONE_FLOW requiere groupId y flowId'),
  UI_LOG: (read) =>
    requireStrings(read, ['message'], 'El comando UI_LOG requiere message'),
  UPDATE_SETTINGS: (read) => {
    const tick = read('tick');
    const groupsMode = read('groupsMode');
    if (tick === undefined && groupsMode === undefined) {
      return new Error('El comando UPDATE_SETTINGS requiere tick o groupsMode');
    }
    if (groupsMode !== undefined && groupsMode !== 'parallel' && groupsMode !== 'sequential') {
      return new Error("groupsMode must be 'parallel' or 'sequential'");
    }
    const readTick = fieldReader(tick);
    return tick === undefined || (isPlainObject(tick)
      && typeof readTick('mode') === 'string'
      && typeof readTick('value') === 'number'
      && typeof readTick('unit') === 'string')
      ? null
      : new Error('El comando UPDATE_SETTINGS requiere tick con mode, value y unit');
  },
  UPDATE_OUTPUT_FOLDER: (read) => {
    const path = read('path');
    return typeof path === 'string' || path === null
      ? null
      : new Error('El comando UPDATE_OUTPUT_FOLDER requiere path (texto o null)');
  },
  CLOSE_WINDOW: (read) =>
    typeof read('confirmed') === 'boolean' ? null : new Error('El comando CLOSE_WINDOW requiere confirmed (booleano)'),
  INSTALL_UPDATE: (read) =>
    requireStringField(read, 'version', 'El comando INSTALL_UPDATE requiere version'),
  CREATE_OUTPUT: (read) =>
    validateConnectorConfig(read)
    ?? requireStringField(read, 'name', 'El comando CREATE_OUTPUT requiere name')
    ?? requireStringField(read, 'technology', 'El comando CREATE_OUTPUT requiere technology'),
  UPDATE_OUTPUT: (read) =>
    validateConnectorConfig(read)
    ?? requireStringField(read, 'outputId', 'El comando UPDATE_OUTPUT requiere outputId'),
  DELETE_OUTPUT: (read) =>
    requireStringField(read, 'outputId', 'El comando DELETE_OUTPUT requiere outputId'),
  SUBSCRIBE_OUTPUT_MONITOR: validateMonitorTarget,
  // Without a target it stops every subscription of the connection
  UNSUBSCRIBE_OUTPUT_MONITOR: noPayload,
  OPEN_OUTPUT_FILE: validateMonitorTarget,
};

export function validateCommand<T extends UICommandType>(
  type: T,
  payload?: UICommandPayloadMap[T]
): Error | null {
  if (!SUPPORTED_COMMANDS.has(type)) {
    return new Error(`The command ${type} is not supported by the current bridge`);
  }
  const validator = VALIDATORS[type];
  if (!validator) {
    return new Error(`Validation not implemented for ${type}`);
  }
  return validator(fieldReader(payload), type);
}
