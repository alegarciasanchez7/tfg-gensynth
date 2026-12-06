import { describe, it, expect } from 'vitest';
import { openedRecording, replayStatus } from '../../../test/replayFixtures';
import { rootReducer, initialState, type AppState } from './index';
import type { Flow, Group, Variable } from '../../types';
import { DEFAULT_PROJECT_SETTINGS } from '../../core/tickSettings';

const flow = (id: string, topic = 't'): Flow => ({
  id,
  name: id,
  technology: 'file',
  connectionStatus: 'disconnected',
  throughput: '0 msg/s',
  hasError: false,
  interval: 1000,
  burst: 1,
  everyTicks: 1,
  topic,
  host: 'localhost',
  port: 0,
  latency: 0,
  enabled: true,
});

const group = (id: string, flows: Flow[]): Group => ({
  id,
  name: id,
  status: 'stopped',
  throughput: '0 msg/s',
  description: '',
  threads: 1,
  outputMode: 'parallel',
  sequentialOrder: 'flow',
  startDelayTicks: 0,
  expanded: false,
  enabled: true,
  flows,
});

const variable = (id: string, description = ''): Variable => ({
  id,
  name: id,
  type: 'numeric',
  scope: 'global',
  config: {},
  description,
});

function withBaseline(saved: { groups: Group[]; variables: Variable[] }, current: { groups: Group[]; variables: Variable[] }): AppState {
  return {
    ...initialState,
    ...current,
    savedState: { ...saved, settings: DEFAULT_PROJECT_SETTINGS },
    settings: DEFAULT_PROJECT_SETTINGS,
  };
}

describe('rootReducer', () => {
  it('stores the open file info', () => {
    const next = rootReducer(initialState, {
      type: 'SET_FILE_INFO',
      payload: { fileName: 'a.gsynth', filePath: '/a.gsynth', fileHandle: null },
    });
    expect([next.currentFileName, next.currentFilePath, next.currentFileHandle]).toEqual(['a.gsynth', '/a.gsynth', null]);
  });

  it('remembers the auto-save choice and the clamped interval', () => {
    const enabled = rootReducer(initialState, { type: 'SET_AUTO_SAVE', payload: false });
    expect(enabled.autoSaveEnabled).toBe(false);
    expect(localStorage.getItem('gensynth-autosave')).toBe('false');

    const interval = rootReducer(initialState, { type: 'SET_AUTO_SAVE_INTERVAL', payload: 1 });
    expect(interval.autoSaveIntervalSeconds).toBe(5);
    expect(localStorage.getItem('gensynth-autosave-interval')).toBe('5');
  });

  it('discarding a new flow removes it and a changed flow reverts it', () => {
    const saved = { groups: [group('g1', [flow('f1')])], variables: [] };
    const state = withBaseline(saved, { groups: [group('g1', [flow('f1', 'edited'), flow('f2')])], variables: [] });

    const withoutNew = rootReducer(state, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'flow', id: 'f2' } });
    expect(withoutNew.groups[0].flows.map((f) => f.id)).toEqual(['f1']);
    expect(withoutNew.isDirty).toBe(true);

    const reverted = rootReducer(withoutNew, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'flow', id: 'f1' } });
    expect(reverted.groups[0].flows[0].topic).toBe('t');
    expect(reverted.isDirty).toBe(false);
  });

  it('discarding a new group removes it', () => {
    const saved = { groups: [group('g1', [])], variables: [] };
    const state = withBaseline(saved, { groups: [group('g1', []), group('g2', [flow('f9')])], variables: [] });

    const next = rootReducer(state, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'group', id: 'g2' } });

    expect(next.groups.map((g) => g.id)).toEqual(['g1']);
    expect(next.isDirty).toBe(false);
  });

  it('discarding a variable reverts it, or removes it when it is new', () => {
    const saved = { groups: [], variables: [variable('v1')] };
    const state = withBaseline(saved, { groups: [], variables: [variable('v1', 'edited'), variable('v2')] });

    const reverted = rootReducer(state, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'variable', id: 'v1' } });
    expect(reverted.variables.map((v) => v.description)).toEqual(['', '']);

    const removed = rootReducer(reverted, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'variable', id: 'v2' } });
    expect(removed.variables.map((v) => v.id)).toEqual(['v1']);
    expect(removed.isDirty).toBe(false);
  });

  it('ignores a discard without a saved baseline', () => {
    const state = { ...initialState, savedState: null };
    expect(rootReducer(state, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'variable', id: 'v1' } })).toBe(state);
    expect(rootReducer(state, { type: 'DISCARD_ALL_CHANGES' })).toBe(state);
  });

  it('logs a plugin rollback reported in the initial state', () => {
    const next = rootReducer({ ...initialState, logs: [] }, {
      type: 'LOAD_INITIAL_STATE',
      payload: {
        groups: [],
        variables: [],
        rollbackReport: { pluginId: 'kafka', message: 'restored 1.0.0', timestamp: 0 },
      },
    });
    expect(next.logs).toHaveLength(1);
    expect(next.logs[0]).toMatchObject({
      level: 'error',
      source: 'SYSTEM',
      message: 'CRITICAL RECOVERY: restored 1.0.0 (Plugin ID: kafka)',
    });
  });

  it('keeps the templates of the loaded flows in the editor buffers', () => {
    const loaded = { ...flow('f1'), template: '{"a":1}' };
    const next = rootReducer({ ...initialState, formatTemplates: { other: 'x' } }, {
      type: 'LOAD_INITIAL_STATE',
      payload: { groups: [group('g1', [loaded, flow('f2')])], variables: [] },
    });
    expect(next.formatTemplates).toEqual({ other: 'x', f1: '{"a":1}' });
  });

  it('keeps the REC state and the last recording saved', () => {
    expect(initialState.recording).toEqual({ state: 'off', path: null, results: ['sent', 'failed'], messages: 0, bytes: 0 });
    const armed = rootReducer(initialState, {
      type: 'SET_RECORDING',
      payload: { state: 'armed', path: '/tmp/run.gsrec', results: ['failed'], messages: 0, bytes: 0 },
    });
    expect(armed.recording.path).toBe('/tmp/run.gsrec');
    // Off without results (REC never armed in the Core): the last choice is proposed again
    const off = rootReducer(armed, { type: 'SET_RECORDING', payload: { state: 'off', path: null, results: [], messages: 0, bytes: 0 } });
    expect(off.recording).toEqual({ state: 'off', path: null, results: ['failed'], messages: 0, bytes: 0 });

    const saved = { path: '/tmp/run.gsrec', messages: 3, sent: 3, failed: 0, dropped: 0, durationMs: 1000, bytes: 90 };
    const withSaved = rootReducer(off, { type: 'SET_LAST_RECORDING', payload: saved });
    expect(withSaved.lastRecording).toEqual(saved);
    expect(rootReducer(withSaved, { type: 'SET_LAST_RECORDING', payload: null }).lastRecording).toBeNull();
  });

  it('enters and leaves replay mode without touching the project', () => {
    const recording = openedRecording();
    const replaying = rootReducer(initialState, { type: 'SET_REPLAY', payload: recording });
    expect(replaying.replay).toBe(recording);
    expect(replaying.groups).toBe(initialState.groups);
    expect(replaying.isDirty).toBe(false);
    expect(rootReducer(replaying, { type: 'SET_REPLAY', payload: null }).replay).toBeNull();

    const status = replayStatus();
    expect(initialState.replayStatus).toBeNull();
    expect(rootReducer(replaying, { type: 'SET_REPLAY_STATUS', payload: status }).replayStatus).toBe(status);
  });

  it('keeps the session folder reported by the Core', () => {
    const started = rootReducer(initialState, { type: 'SET_SESSION_OUTPUT_DIR', payload: '/out/OUTPUT_FILES_1' });
    expect(started.sessionOutputDir).toBe('/out/OUTPUT_FILES_1');
    expect(rootReducer(started, { type: 'SET_SESSION_OUTPUT_DIR', payload: '/out/OUTPUT_FILES_1' })).toBe(started);

    const keptByOlderCore = rootReducer(started, { type: 'LOAD_INITIAL_STATE', payload: { groups: [], variables: [] } });
    expect(keptByOlderCore.sessionOutputDir).toBe('/out/OUTPUT_FILES_1');

    const reconnected = rootReducer(started, {
      type: 'LOAD_INITIAL_STATE',
      payload: { groups: [], variables: [], sessionOutputDir: '/out/OUTPUT_FILES_2' },
    });
    expect(reconnected.sessionOutputDir).toBe('/out/OUTPUT_FILES_2');
  });

  describe('connector editors on load', () => {
    const catalog = [
      { pluginId: 'file', displayName: 'File Output', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false, fields: [] },
      { pluginId: 'rabbitmq', displayName: 'RabbitMQ', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false, fields: [] },
    ];
    const rabbitFlow = { ...flow('f1'), technology: 'rabbitmq', connectorConfig: { exchange: 'old' } };
    const fileFlow = { ...flow('f1'), technology: 'file', connectorConfig: { format: 'json' } };
    const opened = rootReducer({ ...initialState, connectorCatalog: catalog }, {
      type: 'LOAD_INITIAL_STATE',
      payload: { groups: [group('g1', [rabbitFlow])], variables: [], file: { fileName: 'a.gsynth', filePath: null, fileHandle: null } },
    });

    it('opening another file with the same flow ids shows that file\'s connector', () => {
      const reopened = rootReducer(opened, {
        type: 'LOAD_INITIAL_STATE',
        payload: { groups: [group('g1', [fileFlow])], variables: [], file: { fileName: 'b.gsynth', filePath: null, fileHandle: null } },
      });

      expect(reopened.flowConnectorSelections.f1.pluginId).toBe('file');
      expect(reopened.flowConnectorConfigs.f1).toEqual({ format: 'json' });
    });

    it('a resync of the same project keeps the connector being edited', () => {
      const edited = { ...opened, flowConnectorConfigs: { f1: { exchange: 'typing…' } } };
      const resynced = rootReducer(edited, {
        type: 'LOAD_INITIAL_STATE',
        payload: { groups: [group('g1', [rabbitFlow])], variables: [] },
      });

      expect(resynced.flowConnectorConfigs.f1).toEqual({ exchange: 'typing…' });
    });
  });
});

describe('rootReducer outputs', () => {
  const readings = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: {} };
  const baseline = (): AppState => ({
    ...initialState,
    savedState: { groups: [], variables: [], settings: DEFAULT_PROJECT_SETTINGS, outputs: [readings] },
    outputs: [readings],
  });

  it('marks a new or changed output as unsaved, and a deleted one makes the project unsaved', () => {
    const added = rootReducer(baseline(), { type: 'SET_OUTPUTS', payload: [readings, { ...readings, id: 'o2', name: 'b' }] });
    expect(added.isDirty).toBe(true);
    expect([...added.dirtyItems.outputIds]).toEqual(['o2']);

    const renamed = rootReducer(baseline(), { type: 'SET_OUTPUTS', payload: [{ ...readings, name: 'measures' }] });
    expect([...renamed.dirtyItems.outputIds]).toEqual(['o1']);

    const deleted = rootReducer(baseline(), { type: 'SET_OUTPUTS', payload: [] });
    expect(deleted.isDirty).toBe(true);
  });

  it('discards the changes of one output or of the whole project', () => {
    const changed = rootReducer(baseline(), { type: 'SET_OUTPUTS', payload: [{ ...readings, name: 'measures' }, { ...readings, id: 'o2' }] });

    const reverted = rootReducer(changed, { type: 'DISCARD_ITEM_CHANGES', payload: { type: 'output', id: 'o1' } });
    expect(reverted.outputs.map((output) => output.name)).toEqual(['readings', 'readings']);
    expect(reverted.isDirty).toBe(true);

    const all = rootReducer(changed, { type: 'DISCARD_ALL_CHANGES' });
    expect(all.outputs).toEqual([readings]);
    expect(all.isDirty).toBe(false);
  });

  it('takes the outputs of a loaded project as its baseline, and an older core keeps the current ones', () => {
    const loaded = rootReducer(initialState, {
      type: 'LOAD_INITIAL_STATE',
      payload: { groups: [], variables: [], outputs: [readings], file: { fileName: 'p.gsynth', filePath: null, fileHandle: null } },
    });
    expect(loaded.outputs).toEqual([readings]);
    expect(loaded.savedState?.outputs).toEqual([readings]);
    expect(loaded.isDirty).toBe(false);

    const resync = rootReducer(loaded, { type: 'LOAD_INITIAL_STATE', payload: { groups: [], variables: [] } });
    expect(resync.outputs).toEqual([readings]);
  });

  it('a new project has no outputs', () => {
    expect(rootReducer(baseline(), { type: 'NEW_PROJECT' }).outputs).toEqual([]);
  });
});
