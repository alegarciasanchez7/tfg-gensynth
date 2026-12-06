import { describe, it, expect, vi, beforeEach } from 'vitest';
import type { Flow, Group, Variable } from '../../types';
import type { SavedStateSnapshot } from '../reducer';
import { DEFAULT_PROJECT_SETTINGS } from '../../core/tickSettings';

const send = vi.fn();
const getInitialState = vi.fn();

vi.mock('../../core/bridge', () => ({
  default: { send: (...args: unknown[]) => send(...args) },
  CoreCommands: { getInitialState: () => getInitialState() },
}));
vi.mock('sonner', () => ({ toast: { error: vi.fn() } }));

const { buildDiscardCommands, buildDiscardAllCommands, discardItemChanges, discardAllChanges } = await import('./discardActions');

const flow = (id: string, overrides: Partial<Flow> = {}): Flow => ({
  id,
  name: `Flow ${id}`,
  technology: 'rabbitmq',
  connectionStatus: 'disconnected',
  throughput: '0 msg/s',
  hasError: false,
  interval: 1000,
  burst: 1,
  everyTicks: 1,
  topic: 'demo',
  host: 'localhost',
  port: 5672,
  latency: 0,
  enabled: true,
  template: '{"v":1}',
  ...overrides,
});

const group = (id: string, flows: Flow[], overrides: Partial<Group> = {}): Group => ({
  id,
  name: `Group ${id}`,
  status: 'stopped',
  throughput: '0 msg/s',
  description: '',
  threads: 1,
  outputMode: 'parallel',
  sequentialOrder: 'flow',
  startDelayTicks: 0,
  expanded: true,
  enabled: true,
  flows,
  ...overrides,
});

const variable = (id: string, overrides: Partial<Variable> = {}): Variable => ({
  id,
  name: `var_${id}`,
  type: 'numeric',
  scope: 'global',
  config: { min: 0, max: 10 },
  ...overrides,
});

const saved: SavedStateSnapshot = {
  groups: [group('g1', [flow('f1'), flow('f2', { enabled: false })])],
  variables: [variable('v1')],
  settings: DEFAULT_PROJECT_SETTINGS,
};

describe('buildDiscardCommands', () => {
  it('restores the saved configuration of an edited flow', () => {
    const groups = [group('g1', [flow('f1', { port: 9999, template: 'edited' }), flow('f2', { enabled: false })])];

    const commands = buildDiscardCommands(saved, groups, saved.variables, 'flow', 'f1');

    expect(commands).toHaveLength(1);
    expect(commands[0].type).toBe('UPDATE_FLOW_CONFIG');
    expect(commands[0].payload).toMatchObject({ groupId: 'g1', flowId: 'f1', port: 5672, template: '{"v":1}' });
  });

  it('restores the saved event loss of a flow (missing = 0)', () => {
    const savedWithLoss: SavedStateSnapshot = {
      ...saved,
      groups: [group('g1', [flow('f1', { lossPercent: 10, outageEveryTicks: 8 }), flow('f2', { enabled: false })])],
    };
    const groups = [group('g1', [flow('f1', { lossPercent: 50, outageEveryTicks: 4, outageDurationTicks: 2 }), flow('f2', { enabled: false })])];

    const commands = buildDiscardCommands(savedWithLoss, groups, saved.variables, 'flow', 'f1');

    expect(commands[0].payload).toMatchObject({ lossPercent: 10, outageEveryTicks: 8, outageDurationTicks: 0 });
  });

  it('recreates a deleted flow with its event loss', () => {
    const savedWithLoss: SavedStateSnapshot = {
      ...saved,
      groups: [group('g1', [flow('f1'), flow('f2', { lossPercent: 5, outageEveryTicks: 6, outageDurationTicks: 1 })])],
    };
    const groups = [group('g1', [flow('f1')])];

    const commands = buildDiscardCommands(savedWithLoss, groups, saved.variables, 'group', 'g1');
    const create = commands.find((c) => c.type === 'CREATE_FLOW');

    expect(create?.payload).toMatchObject({ flowId: 'f2', lossPercent: 5, outageEveryTicks: 6, outageDurationTicks: 1 });
  });

  it('deletes a flow created after the last save', () => {
    const groups = [group('g1', [...saved.groups[0].flows, flow('f3')])];

    expect(buildDiscardCommands(saved, groups, saved.variables, 'flow', 'f3')).toEqual([
      { type: 'DELETE_FLOW', payload: { groupId: 'g1', flowId: 'f3' } },
    ]);
  });

  it('reverts a group: its properties, edited/new flows and restores deleted flows with their ids', () => {
    const groups = [group('g1', [flow('f1', { name: 'Renamed' }), flow('f3')], { threads: 8 })];

    const commands = buildDiscardCommands(saved, groups, saved.variables, 'group', 'g1');

    expect(commands.map((c) => c.type)).toEqual([
      'UPDATE_GROUP_CONFIG',
      'UPDATE_FLOW_CONFIG',
      'CREATE_FLOW',
      'UPDATE_FLOW_CONFIG',
      'DELETE_FLOW',
    ]);
    expect(commands[0].payload).toMatchObject({ groupId: 'g1', threads: 1 });
    expect(commands[1].payload).toMatchObject({ flowId: 'f1', name: 'Flow f1' });
    expect(commands[2].payload).toMatchObject({ groupId: 'g1', flowId: 'f2' });
    // CREATE_FLOW ignores `enabled`, so a disabled flow is disabled right after
    expect(commands[3].payload).toEqual({ groupId: 'g1', flowId: 'f2', enabled: false });
    expect(commands[4].payload).toEqual({ groupId: 'g1', flowId: 'f3' });
  });

  it('restores the saved order of the flows and the sequential order', () => {
    const groups = [group('g1', [flow('f2', { enabled: false }), flow('f1')], { sequentialOrder: 'random' })];

    const commands = buildDiscardCommands(saved, groups, saved.variables, 'group', 'g1');

    expect(commands.map((c) => c.type)).toEqual(['UPDATE_GROUP_CONFIG', 'UPDATE_GROUP_CONFIG']);
    expect(commands[0].payload).toMatchObject({ groupId: 'g1', sequentialOrder: 'flow' });
    expect(commands[1].payload).toEqual({ groupId: 'g1', flowIds: ['f1', 'f2'] });
  });

  it('puts a restored flow back in its saved place', () => {
    const groups = [group('g1', [flow('f2', { enabled: false })])];

    const commands = buildDiscardCommands(saved, groups, saved.variables, 'group', 'g1');

    expect(commands[0]).toMatchObject({ type: 'CREATE_FLOW', payload: { flowId: 'f1' } });
    // CREATE_FLOW adds f1 at the end, so the saved order is set last
    expect(commands[commands.length - 1]).toEqual({ type: 'UPDATE_GROUP_CONFIG', payload: { groupId: 'g1', flowIds: ['f1', 'f2'] } });
  });

  it('sends nothing for an unchanged group', () => {
    expect(buildDiscardCommands(saved, saved.groups, saved.variables, 'group', 'g1')).toEqual([]);
  });

  it('deletes a group created after the last save', () => {
    const groups = [...saved.groups, group('g2', [flow('f9')])];
    expect(buildDiscardCommands(saved, groups, saved.variables, 'group', 'g2')).toEqual([
      { type: 'DELETE_GROUP', payload: { groupId: 'g2' } },
    ]);
  });

  it('restores a variable, clearing references the saved version did not have', () => {
    const variables = [variable('v1', { scope: 'local', flowId: 'f1', config: { min: 5, max: 6 } })];

    expect(buildDiscardCommands(saved, saved.groups, variables, 'variable', 'v1')).toEqual([
      {
        type: 'UPDATE_VARIABLE',
        payload: {
          variableId: 'v1',
          name: 'var_v1',
          type: 'numeric',
          scope: 'global',
          flowId: null,
          groupId: null,
          config: { min: 0, max: 10 },
        },
      },
    ]);
  });

  it('deletes a variable created after the last save', () => {
    const variables = [...saved.variables, variable('v2')];
    expect(buildDiscardCommands(saved, saved.groups, variables, 'variable', 'v2')).toEqual([
      { type: 'DELETE_VARIABLE', payload: { variableId: 'v2' } },
    ]);
  });
});

describe('discardItemChanges', () => {
  beforeEach(() => {
    send.mockReset();
    getInitialState.mockReset();
  });

  const edited = [group('g1', [flow('f1', { port: 9999 }), flow('f2', { enabled: false })])];

  it('reverts the UI and sends the revert commands to the Core', async () => {
    send.mockResolvedValue({ status: 'ok' });
    const dispatch = vi.fn();

    await discardItemChanges(
      { dispatch, isConnected: true, savedState: saved, groups: edited, variables: saved.variables, settings: DEFAULT_PROJECT_SETTINGS },
      'flow',
      'f1',
    );

    expect(dispatch).toHaveBeenCalledWith({ type: 'DISCARD_ITEM_CHANGES', payload: { type: 'flow', id: 'f1' } });
    expect(send).toHaveBeenCalledWith('UPDATE_FLOW_CONFIG', expect.objectContaining({ flowId: 'f1', port: 5672 }));
  });

  it('only reverts the UI when not connected to the Core', async () => {
    const dispatch = vi.fn();

    await discardItemChanges(
      { dispatch, isConnected: false, savedState: saved, groups: edited, variables: saved.variables, settings: DEFAULT_PROJECT_SETTINGS },
      'flow',
      'f1',
    );

    expect(dispatch).toHaveBeenCalledWith({ type: 'DISCARD_ITEM_CHANGES', payload: { type: 'flow', id: 'f1' } });
    expect(send).not.toHaveBeenCalled();
  });

  it('resyncs with the Core when a revert command fails', async () => {
    send.mockRejectedValue(new Error('NOT_FOUND'));
    getInitialState.mockResolvedValue(undefined);
    const dispatch = vi.fn();

    await discardItemChanges(
      { dispatch, isConnected: true, savedState: saved, groups: edited, variables: saved.variables, settings: DEFAULT_PROJECT_SETTINGS },
      'flow',
      'f1',
    );

    expect(dispatch).toHaveBeenCalledWith(expect.objectContaining({ type: 'ADD_LOG' }));
    expect(getInitialState).toHaveBeenCalledTimes(1);
  });
});

describe('buildDiscardAllCommands', () => {
  it('sends nothing when nothing changed', () => {
    expect(buildDiscardAllCommands(saved, saved.groups, saved.variables, DEFAULT_PROJECT_SETTINGS)).toEqual([]);
  });

  it('reverts edited items, deletes new ones and recreates deleted ones with their ids', () => {
    const groups = [group('g2', [flow('f9')], { name: 'New group' })];
    const variables = [variable('v1', { name: 'renamed' }), variable('v2')];

    const commands = buildDiscardAllCommands(saved, groups, variables, DEFAULT_PROJECT_SETTINGS);

    expect(commands.map((command) => command.type)).toEqual([
      'DELETE_GROUP', // g2 was created after the save
      'CREATE_GROUP', // g1 was deleted after the save
      'CREATE_FLOW',
      'CREATE_FLOW',
      'UPDATE_FLOW_CONFIG', // f2 was saved disabled
      'UPDATE_VARIABLE', // v1 was renamed
      'DELETE_VARIABLE', // v2 was created after the save
    ]);
    expect(commands[1].payload).toMatchObject({ groupId: 'g1', name: 'Group g1', outputMode: 'parallel' });
    expect(commands[2].payload).toMatchObject({ groupId: 'g1', flowId: 'f1' });
  });

  it('recreates deleted variables and reverts the tick settings', () => {
    const fastTicks = { tick: { mode: 'FIXED_RATE' as const, value: 100, unit: 'MILLISECONDS' as const }, groupsMode: 'parallel' as const };

    const commands = buildDiscardAllCommands(saved, saved.groups, [], fastTicks);

    expect(commands).toEqual([
      { type: 'CREATE_VARIABLE', payload: expect.objectContaining({ variableId: 'v1', name: 'var_v1' }) },
      { type: 'UPDATE_SETTINGS', payload: DEFAULT_PROJECT_SETTINGS },
    ]);
  });
});

describe('discardAllChanges', () => {
  beforeEach(() => {
    send.mockReset();
    getInitialState.mockReset();
  });

  it('reverts the UI and sends the revert commands to the Core', async () => {
    send.mockResolvedValue({ status: 'ok' });
    const dispatch = vi.fn();
    const edited = [group('g1', [flow('f1', { port: 9999 }), flow('f2', { enabled: false })])];

    await discardAllChanges({
      dispatch,
      isConnected: true,
      savedState: saved,
      groups: edited,
      variables: saved.variables,
      settings: DEFAULT_PROJECT_SETTINGS,
    });

    expect(dispatch).toHaveBeenCalledWith({ type: 'DISCARD_ALL_CHANGES' });
    expect(send).toHaveBeenCalledWith('UPDATE_FLOW_CONFIG', expect.objectContaining({ flowId: 'f1', port: 5672 }));
  });
});

describe('discard with outputs', () => {
  const readings = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: { fileName: 'a' } };
  const savedWithOutputs: SavedStateSnapshot = {
    ...saved,
    outputs: [readings],
    groups: saved.groups.map((g) => ({ ...g, flows: g.flows.map((f) => ({ ...f, outputId: 'o1' })) })),
  };

  it('recreates a deleted output before the flows and deletes a new one after them', () => {
    const fresh = { id: 'o2', name: 'new', technology: 'file', connectorConfig: {} };
    const groups = [group('g1', [flow('f1', { outputId: 'o2' }), flow('f2', { enabled: false })])];

    const commands = buildDiscardAllCommands(savedWithOutputs, groups, saved.variables, DEFAULT_PROJECT_SETTINGS, [fresh]);
    const types = commands.map((command) => command.type);

    expect(types[0]).toBe('CREATE_OUTPUT');
    expect(commands[0].payload).toMatchObject({ outputId: 'o1', name: 'readings' });
    expect(types.indexOf('UPDATE_FLOW_CONFIG')).toBeGreaterThan(0);
    const update = commands.find((command) => command.type === 'UPDATE_FLOW_CONFIG')?.payload;
    expect(update).toMatchObject({ flowId: 'f1', outputId: 'o1' });
    // The connector of a flow is that of its output: the Core refuses it in UPDATE_FLOW_CONFIG
    expect(update).not.toHaveProperty('technology');
    expect(update).not.toHaveProperty('connectorConfig');
    expect(types[types.length - 1]).toBe('DELETE_OUTPUT');
    expect(commands[commands.length - 1].payload).toEqual({ outputId: 'o2' });
  });

  it('recreates the deleted output of a flow before giving the flow its saved fields', () => {
    const groups = [group('g1', [flow('f1', { outputId: 'o2' })])];

    const commands = buildDiscardCommands(savedWithOutputs, groups, saved.variables, 'flow', 'f1', []);

    expect(commands.map((command) => command.type)).toEqual(['CREATE_OUTPUT', 'UPDATE_FLOW_CONFIG']);
    expect(commands[1].payload).toMatchObject({ flowId: 'f1', outputId: 'o1' });
  });

  it('restores the saved settings of an edited output, and deletes one created after the save', () => {
    const edited = { ...readings, name: 'measures' };

    expect(buildDiscardCommands(savedWithOutputs, saved.groups, saved.variables, 'output', 'o1', [edited])).toEqual([
      { type: 'UPDATE_OUTPUT', payload: { outputId: 'o1', name: 'readings', technology: 'file', connectorConfig: { fileName: 'a' } } },
    ]);
    expect(buildDiscardCommands(savedWithOutputs, saved.groups, saved.variables, 'output', 'o9', [])).toEqual([
      { type: 'DELETE_OUTPUT', payload: { outputId: 'o9' } },
    ]);
  });

  it('restores the groups mode of the project settings', () => {
    const commands = buildDiscardAllCommands(saved, saved.groups, saved.variables, { ...DEFAULT_PROJECT_SETTINGS, groupsMode: 'sequential' });

    expect(commands).toEqual([{ type: 'UPDATE_SETTINGS', payload: DEFAULT_PROJECT_SETTINGS }]);
  });
});
